package com.walnut.redstone.ether.s3.path;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import com.pinecone.framework.system.prototype.Pinenut;
import com.walnut.redstone.ether.s3.error.S3ErrorCode;
import com.walnut.redstone.ether.s3.error.S3ProtocolException;

public class S3PathStyleResolver implements Pinenut {
    public String normalizeBucketName( String bucketName ) {
        String ret = bucketName == null ? "" : bucketName.trim();
        if ( ret.isEmpty() || ret.contains( "/" ) ) {
            throw new S3ProtocolException( S3ErrorCode.INVALID_ARGUMENT, "Bucket name is invalid." );
        }
        return ret;
    }

    public String normalizeKey( String key ) {
        String value = this.normalizePrefix( key );
        if ( value.isEmpty() ) {
            throw new S3ProtocolException( S3ErrorCode.INVALID_ARGUMENT, "Object key should not be blank." );
        }
        return value;
    }

    // Servlet query parameters and application keys are already decoded.
    public String normalizePrefix( String prefix ) {
        String value = prefix == null ? "" : prefix;
        if ( !value.equals( value.trim() ) || value.contains( "\\" ) || value.startsWith( "/" )
                || value.contains( "//" ) || value.indexOf( '\0' ) >= 0 || value.indexOf( ':' ) >= 0 ) {
            throw new S3ProtocolException( S3ErrorCode.INVALID_ARGUMENT, "Unsupported object path." );
        }
        for ( String segment : value.split( "/" ) ) {
            if ( !segment.equals( segment.trim() ) || segment.endsWith( "." )
                    || segment.regionMatches( true, 0, ".uofs-mpu-", 0, 10 )
                    || segment.regionMatches( true, 0, ".uofs-stage-", 0, 12 )
                    || ".uofs-directory-v1".equalsIgnoreCase( segment ) ) {
                throw new S3ProtocolException( S3ErrorCode.INVALID_ARGUMENT, "Unsupported object key segment." );
            }
            if ( ".".equals( segment ) || "..".equals( segment ) ) {
                throw new S3ProtocolException( S3ErrorCode.INVALID_ARGUMENT, "Relative object paths are not supported." );
            }
        }
        return value;
    }

    public String decodePath( String path ) {
        try {
            return URLDecoder.decode( path.replace( "+", "%2B" ), StandardCharsets.UTF_8 );
        }
        catch ( IllegalArgumentException ex ) {
            throw new S3ProtocolException( S3ErrorCode.INVALID_ARGUMENT, "Invalid path encoding." );
        }
    }

    public String displayPath( String key ) {
        String normalized = this.normalizeKey( key );
        return "/" + normalized;
    }

    public String keyFromRequestPath( String pathWithinMapping, String bucketName ) {
        String path = pathWithinMapping == null ? "" : pathWithinMapping;
        int start = path.startsWith( "/" ) ? 1 : 0;
        int slash = path.indexOf( '/', start );
        if ( slash < 0 || !this.decodePath( path.substring( start, slash ) ).equals( bucketName ) ) {
            throw new S3ProtocolException( S3ErrorCode.INVALID_ARGUMENT, "Invalid bucket path." );
        }
        String value = path.substring( slash + 1 );
        return this.normalizeKey( this.decodePath( value ) );
    }
}
