package com.walnut.redstone.ether.s3.http;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.function.Function;

import com.walnut.redstone.ether.s3.error.S3ErrorCode;
import com.walnut.redstone.ether.s3.error.S3ProtocolException;
import com.walnut.redstone.ether.s3.model.S3Checksums;

/** AWS SDK v2 unsigned payload with exactly one trailing checksum. No signed chunk extensions. */
public final class S3ChunkedInputStream extends InputStream {
    private final InputStream source;
    private final String trailer;
    private final long length;
    private long remaining;
    private long decoded;
    private String checksum;

    public S3ChunkedInputStream( InputStream source, Function<String, String> headers ) {
        this.source = source;
        this.trailer = headers.apply( "x-amz-trailer" );
        if ( !"aws-chunked".equalsIgnoreCase( headers.apply( "Content-Encoding" ) )
                || !"STREAMING-UNSIGNED-PAYLOAD-TRAILER".equals( headers.apply( "x-amz-content-sha256" ) )
                || this.trailer == null || S3Checksums.SUPPORTED.stream().map( S3Checksums::header )
                        .noneMatch( this.trailer::equalsIgnoreCase ) || headers.apply( this.trailer ) != null ) {
            throw new S3ProtocolException( S3ErrorCode.NOT_IMPLEMENTED, "Unsupported streaming payload." );
        }
        try {
            this.length = Long.parseLong( headers.apply( "x-amz-decoded-content-length" ) );
        }
        catch ( NumberFormatException invalid ) {
            throw this.malformed();
        }
        if ( this.length < 0 ) {
            throw this.malformed();
        }
    }

    public long length() {
        return this.length;
    }

    public String checksum( String name ) {
        return this.trailer.equalsIgnoreCase( name ) ? this.checksum : null;
    }

    private S3ProtocolException malformed() {
        return new S3ProtocolException( S3ErrorCode.INVALID_REQUEST, "Invalid aws-chunked payload." );
    }

    private String line() throws IOException {
        StringBuilder result = new StringBuilder();
        while ( result.length() < 256 ) {
            int c = this.source.read();
            if ( c == '\r' && this.source.read() == '\n' ) {
                return result.toString();
            }
            if ( c < 32 || c > 126 ) {
                throw this.malformed();
            }
            result.append( (char) c );
        }
        throw this.malformed();
    }

    private long nextSize() throws IOException {
        String token = this.line();
        if ( !token.matches( "[a-fA-F0-9]{1,15}" ) ) {
            throw this.malformed();
        }
        return Long.parseLong( token, 16 );
    }

    public void finish() throws IOException {
        if ( this.checksum != null ) {
            return;
        }
        if ( this.decoded != this.length || this.remaining != 0 || this.nextSize() != 0 ) {
            throw this.malformed();
        }
        String value = this.line();
        if ( !value.toLowerCase( Locale.ROOT ).startsWith( this.trailer.toLowerCase( Locale.ROOT ) + ":" )
                || !this.line().isEmpty() || this.source.read() != -1 ) {
            throw this.malformed();
        }
        this.checksum = value.substring( this.trailer.length() + 1 ).trim();
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return this.read( one, 0, 1 ) < 0 ? -1 : one[0] & 255;
    }

    @Override
    public int read( byte[] data, int off, int len ) throws IOException {
        if ( len == 0 ) {
            return 0;
        }
        if ( this.decoded == this.length ) {
            this.finish();
            return -1;
        }
        if ( this.remaining == 0 ) {
            this.remaining = this.nextSize();
            if ( this.remaining == 0 || this.remaining > this.length - this.decoded ) {
                throw this.malformed();
            }
        }
        int actual = this.source.read( data, off, (int) Math.min( this.remaining, len ) );
        if ( actual <= 0 ) {
            throw this.malformed();
        }
        this.decoded += actual;
        this.remaining -= actual;
        if ( this.remaining == 0 && !this.line().isEmpty() ) {
            throw this.malformed();
        }
        return actual;
    }
}
