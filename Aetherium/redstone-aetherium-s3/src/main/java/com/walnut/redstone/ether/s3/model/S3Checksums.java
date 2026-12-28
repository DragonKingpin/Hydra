package com.walnut.redstone.ether.s3.model;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.zip.CRC32;
import java.util.zip.CRC32C;

import com.walnut.redstone.ether.s3.error.S3ErrorCode;
import com.walnut.redstone.ether.s3.error.S3ProtocolException;

public final class S3Checksums {
    public static final Set<String> SUPPORTED = Set.of( "SHA256", "CRC32", "CRC32C" );
    public static final S3Checksums EMPTY = new Accumulator().finish();
    private final Map<String, byte[]> values;

    private S3Checksums( Accumulator digest ) {
        this.values = Map.of( "SHA256", digest.sha.digest(), "MD5", digest.md5.digest(),
                "CRC32", bytes( digest.crc.getValue() ), "CRC32C", bytes( digest.crcC.getValue() ) );
    }

    /** Restore the four values from one complete object scan. */
    public S3Checksums( byte[] sha256, byte[] md5, byte[] crc32, byte[] crc32c ) {
        if ( sha256.length != 32 || md5.length != 16 || crc32.length != 4 || crc32c.length != 4 ) {
            throw new IllegalArgumentException( "Invalid stored checksum length." );
        }
        this.values = Map.of( "SHA256", sha256.clone(), "MD5", md5.clone(), "CRC32", crc32.clone(), "CRC32C", crc32c.clone() );
    }

    private static byte[] bytes( long value ) {
        return ByteBuffer.allocate( 4 ).putInt( (int) value ).array();
    }

    public String etag() {
        return "\"" + Base64.getUrlEncoder().withoutPadding().encodeToString( this.values.get( "SHA256" ) ) + "\"";
    }

    public String value( String algorithm ) {
        return Base64.getEncoder().encodeToString( this.values.get( algorithm ) );
    }

    public static String header( String algorithm ) {
        return "x-amz-checksum-" + algorithm.toLowerCase( Locale.ROOT );
    }

    public void require( String algorithm, String expected ) {
        if ( expected == null ) {
            return;
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode( expected );
        }
        catch ( IllegalArgumentException invalid ) {
            throw new S3ProtocolException( S3ErrorCode.INVALID_DIGEST, "Invalid Base64 checksum." );
        }
        if ( decoded.length != this.values.get( algorithm ).length ) {
            throw new S3ProtocolException( S3ErrorCode.INVALID_DIGEST, "Invalid checksum length." );
        }
        if ( !MessageDigest.isEqual( decoded, this.values.get( algorithm ) ) ) {
            throw new S3ProtocolException( S3ErrorCode.BAD_DIGEST, "Object checksum mismatch." );
        }
    }

    public String verify( Function<String, String> headers ) {
        this.require( "MD5", headers.apply( "Content-MD5" ) );
        String requested = headers.apply( "x-amz-sdk-checksum-algorithm" );
        String selected = null;
        for ( String algorithm : SUPPORTED ) {
            String supplied = headers.apply( header( algorithm ) );
            if ( supplied != null ) {
                this.require( algorithm, supplied );
                selected = algorithm;
            }
        }
        if ( requested != null && ( !SUPPORTED.contains( requested ) || headers.apply( header( requested ) ) == null ) ) {
            throw new S3ProtocolException( S3ErrorCode.INVALID_REQUEST, "Missing or unsupported request checksum." );
        }
        return requested != null ? requested : selected;
    }

    /** Single pass over a channel, for both incoming bytes and lazy metadata computation. */
    public static final class Accumulator extends OutputStream {
        private final MessageDigest sha;
        private final MessageDigest md5;
        private final CRC32 crc = new CRC32();
        private final CRC32C crcC = new CRC32C();
        private long length;

        public Accumulator() {
            try {
                this.sha = MessageDigest.getInstance( "SHA-256" );
                this.md5 = MessageDigest.getInstance( "MD5" );
            }
            catch ( NoSuchAlgorithmException ex ) {
                throw new IllegalStateException( ex );
            }
        }

        @Override
        public void write( int b ) {
            this.write( new byte[]{ (byte) b }, 0, 1 );
        }

        @Override
        public void write( byte[] bytes, int start, int size ) {
            this.sha.update( bytes, start, size );
            this.md5.update( bytes, start, size );
            this.crc.update( bytes, start, size );
            this.crcC.update( bytes, start, size );
            this.length += size;
        }

        public long length() {
            return this.length;
        }

        public InputStream wrap( InputStream source ) {
            return new FilterInputStream( source ) {
                @Override
                public int read( byte[] buffer, int offset, int count ) throws IOException {
                    int n = this.in.read( buffer, offset, count );
                    if ( n > 0 ) {
                        Accumulator.this.write( buffer, offset, n );
                    }
                    return n;
                }

                @Override
                public int read() throws IOException {
                    int b = this.in.read();
                    if ( b >= 0 ) {
                        Accumulator.this.write( b );
                    }
                    return b;
                }
            };
        }

        public S3Checksums finish() {
            return new S3Checksums( this );
        }
    }
}
