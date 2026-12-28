package com.pinecone.hydra.storage.volume.medium;

import com.pinecone.hydra.storage.volume.core.VolumePhysicalType;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.UUID;

/** A physical medium is not a mount. Only explicit initialization or offline binding may write its identity. */
public final class MediumIdentity {
    private final Path mRoot;
    private final Path mMarker;
    private final boolean mbBlock;
    private final byte[] mExpected;

    public MediumIdentity( Path root, String guid, VolumePhysicalType type, String home ) {
        if ( !root.isAbsolute() || root.normalize().getParent() == null
                || type != VolumePhysicalType.BLOCK && type != VolumePhysicalType.OBJECT ) {
            throw new IllegalArgumentException( "Invalid physical root or type." );
        }
        this.mRoot = root.normalize();
        this.mbBlock = type == VolumePhysicalType.BLOCK;
        if ( this.mbBlock ) {
            this.mMarker = this.mRoot.resolveSibling( this.mRoot.getFileName() + ".identity" );
        }
        else {
            this.mMarker = marker( this.mRoot, home );
        }
        this.mExpected = ( "format=hydra-volume\nversion=1\nphysicalGuid=" + UUID.fromString( guid )
                + "\nphysicalType=" + type.name() + "\n" ).getBytes( StandardCharsets.UTF_8 );
    }

    public static Path marker( Path root, String home ) {
        Path part = Path.of( home );
        if ( home.isBlank() || part.getRoot() != null || !part.normalize().equals( part )
                || part.startsWith( ".." ) ) {
            throw new IllegalArgumentException( "Invalid private volume directory." );
        }
        return root.resolve( part ).resolve( "volume.identity" );
    }

    public Path marker() {
        return this.mMarker;
    }

    public static void probe( Path root, boolean block ) throws IOException {
        if ( !root.isAbsolute() || root.normalize().getParent() == null ) {
            throw new IOException( "Invalid physical root." );
        }
        Path candidate = root.normalize();
        if ( block && !Files.notExists( candidate, LinkOption.NOFOLLOW_LINKS ) ) {
            throw new IOException( "BLOCK creation requires a new file." );
        }
        if ( !block && Files.isDirectory( candidate, LinkOption.NOFOLLOW_LINKS ) ) {
            try ( var entries = Files.newDirectoryStream( candidate ) ) {
                if ( entries.iterator().hasNext() ) {
                    throw new IOException( "OBJECT creation requires an empty root." );
                }
            }
        }
        else {
            while ( candidate != null && Files.notExists( candidate, LinkOption.NOFOLLOW_LINKS ) ) {
                candidate = candidate.getParent();
            }
            if ( candidate == null || !Files.isDirectory( candidate, LinkOption.NOFOLLOW_LINKS ) ) {
                throw new IOException( "Physical parent unavailable." );
            }
        }
        if ( !Files.isWritable( candidate ) || !Files.isReadable( candidate ) ) {
            throw new IOException( "Physical parent is not accessible." );
        }
    }

    public void initialize() throws IOException {
        probe( this.mRoot, this.mbBlock );
        if ( this.mbBlock ) {
            Files.createDirectories( this.mRoot.getParent() );
            if ( !Files.notExists( this.mMarker, LinkOption.NOFOLLOW_LINKS ) ) {
                throw new IOException( "BLOCK sidecar already exists." );
            }
            Files.createFile( this.mRoot );
        }
        else {
            Files.createDirectories( this.mRoot );
            probe( this.mRoot, false );
            // Claim the first private component exclusively, even for nested homes.
            Files.createDirectory( this.mRoot.resolve( this.mRoot.relativize( this.mMarker.getParent() ).getName( 0 ) ) );
            Files.createDirectories( this.mMarker.getParent() );
        }
        this.bindExisting( 0L );
    }

    public BasicFileAttributes inspect( long minimum ) throws IOException {
        var attrs = Files.readAttributes( this.mRoot, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS );
        if ( this.mbBlock ) {
            if ( !attrs.isRegularFile() || minimum < 0 || attrs.size() < minimum ) {
                throw new IOException( "Missing or truncated BLOCK medium: " + this.mRoot );
            }
        }
        else {
            if ( !attrs.isDirectory() ) {
                throw new IOException( "Invalid OBJECT medium: " + this.mRoot );
            }
            requireDirectories( this.mRoot, this.mMarker.getParent(), false );
        }
        return attrs;
    }

    /** Only called by initialize or the offline migration tool. Never replaces a partial marker. */
    public void bindExisting( long minimum ) throws IOException {
        this.inspect( minimum );
        try ( var channel = FileChannel.open( this.mMarker, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE ) ) {
            ByteBuffer buffer = ByteBuffer.wrap( this.mExpected );
            while ( buffer.hasRemaining() ) {
                if ( channel.write( buffer ) <= 0 ) {
                    throw new IOException( "Cannot persist physical identity." );
                }
            }
            channel.force( true );
        }
        this.verify( minimum );
    }

    public BasicFileAttributes verify( long minimum ) throws MediumUnavailableException {
        try {
            return this.check( minimum );
        }
        catch ( IOException failure ) {
            throw new MediumUnavailableException( "Cannot verify medium: " + this.mRoot, failure );
        }
    }

    private BasicFileAttributes check( long minimum ) throws IOException {
        var attrs = this.inspect( minimum );
        if ( !Files.isRegularFile( this.mMarker, LinkOption.NOFOLLOW_LINKS ) ) {
            throw new IOException( "Missing physical identity: " + this.mMarker );
        }
        try ( var input = Files.newInputStream( this.mMarker, LinkOption.NOFOLLOW_LINKS ) ) {
            if ( !Arrays.equals( this.mExpected, input.readNBytes( this.mExpected.length + 1 ) ) ) {
                throw new IOException( "Mismatched or invalid physical identity: " + this.mMarker );
            }
        }
        return attrs;
    }

    /** Never recursively recreate a lost mount or its private home during ordinary IO. */
    public static void requireDirectories( Path anchor, Path parent, boolean create ) throws IOException {
        if ( !parent.startsWith( anchor ) || !Files.isDirectory( anchor, LinkOption.NOFOLLOW_LINKS ) ) {
            throw new IOException( "Invalid storage anchor: " + anchor );
        }
        Path current = anchor;
        for ( Path part : anchor.relativize( parent ) ) {
            current = current.resolve( part );
            if ( create && Files.notExists( current, LinkOption.NOFOLLOW_LINKS ) ) {
                try {
                    Files.createDirectory( current );
                }
                catch ( java.nio.file.FileAlreadyExistsException concurrent ) {
                    // Validate the winner below.
                }
            }
            if ( !Files.isDirectory( current, LinkOption.NOFOLLOW_LINKS ) ) {
                throw new IOException( "Invalid storage directory: " + current );
            }
        }
    }
}
