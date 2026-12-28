package com.pinecone.hydra.storage.file.composition;

import com.pinecone.hydra.storage.file.external.NativeFileIdentity;
import com.pinecone.hydra.storage.file.staging.StagingFileSegment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.UUID;

/** A journal-local native generation. The lookup GUID is not a file node or authority to remove a file. */
final class NativeReceipt {
    private static final String FORMAT = "native2";
    final String mszCandidate;
    final String mszAttribute;
    private final String mszStamp;
    private final String mszDigest;

    private NativeReceipt( String szCandidate, String szStamp, String szDigest, String szAttribute ) {
        this.mszCandidate = szCandidate;
        this.mszStamp = szStamp;
        this.mszDigest = szDigest;
        this.mszAttribute = szAttribute;
    }

    static String stamp( Path file ) throws IOException {
        String stamp = NativeFileIdentity.contentStamp( file );
        if ( NativeFileIdentity.isWeak( stamp ) ) {
            String token = NativeComposition.optionalToken( file );
            if ( token == null ) {
                return null;
            }
            return token + ":" + stamp;
        }
        return stamp;
    }

    static NativeReceipt prepare( StagingFileSegment segment, Path target, String szDigest, String szAttribute ) throws IOException {
        NativeComposition.verify( segment, target );
        String stamp = stamp( segment.storage );
        if ( stamp == null || szDigest == null || szDigest.isEmpty() ) {
            throw new IOException( "Missing native publication evidence." );
        }
        return new NativeReceipt( segment.guid, stamp, szDigest, szAttribute );
    }

    static String lookup( String szBucket, String szPath, String szStamp ) {
        String name = FORMAT + "\n" + szBucket + "\n" + szPath.length() + ":" + szPath + szStamp;
        return UUID.nameUUIDFromBytes( name.getBytes( StandardCharsets.UTF_8 ) ).toString();
    }

    String lookup( String szBucket, String szPath ) {
        return lookup( szBucket, szPath, this.mszStamp );
    }

    private static String encode( String value ) {
        return Base64.getEncoder().encodeToString( value.getBytes( StandardCharsets.UTF_8 ) );
    }

    private static String decode( String value ) {
        return new String( Base64.getDecoder().decode( value ), StandardCharsets.UTF_8 );
    }

    String serialize() {
        String attribute = "";
        if ( this.mszAttribute != null ) {
            attribute = encode( this.mszAttribute );
        }
        return String.join( ".", FORMAT, this.mszCandidate, encode( this.mszStamp ), this.mszDigest, attribute );
    }

    static NativeReceipt parse( String value ) throws IOException {
        if ( value != null && value.matches( "[a-f0-9-]{36}" ) ) {
            // The old COMMITTING format only held the candidate GUID.
            return new NativeReceipt( value, null, null, null );
        }
        if ( value != null ) {
            String[] fields = value.split( "[.]", -1 );
            if ( fields.length == 5 && FORMAT.equals( fields[0] ) && fields[1].matches( "[a-f0-9-]{36}" ) ) {
                try {
                    String attribute = null;
                    if ( !fields[4].isEmpty() ) {
                        attribute = decode( fields[4] );
                    }
                    return new NativeReceipt( fields[1], decode( fields[2] ), fields[3], attribute );
                }
                catch ( IllegalArgumentException invalid ) {
                    throw new IOException( "Malformed native publication receipt.", invalid );
                }
            }
        }
        throw new IOException( "Invalid native publication receipt." );
    }

    boolean current( String szStamp, String szDigest ) {
        return this.mszStamp != null && this.mszStamp.equals( szStamp ) && this.mszDigest.equals( szDigest );
    }

    boolean legacy() {
        return this.mszStamp == null;
    }

    boolean matches( Path file, StagingFileSegment segment, boolean bRecover ) throws IOException {
        if ( !NativeComposition.matches( file, segment.identity ) ) {
            return false;
        }
        if ( this.legacy() ) {
            return !segment.identity.startsWith( "p2:" );
        }
        if ( !this.mszStamp.equals( stamp( file ) ) ) {
            return false;
        }
        // A normal commit already streamed the candidate. Only an interrupted switch needs a full re-read.
        return !bRecover || this.current( this.mszStamp, digest( file ) ) && this.mszStamp.equals( stamp( file ) );
    }

    static String digest( Path path ) throws IOException {
        try ( InputStream input = Files.newInputStream( path, LinkOption.NOFOLLOW_LINKS ) ) {
            MessageDigest sha = MessageDigest.getInstance( "SHA-256" );
            byte[] buffer = new byte[128 * 1024];
            int n;
            while ( ( n = input.read( buffer ) ) != -1 ) {
                sha.update( buffer, 0, n );
            }
            return Base64.getEncoder().encodeToString( sha.digest() );
        }
        catch ( NoSuchAlgorithmException impossible ) {
            throw new IOException( impossible );
        }
    }
}
