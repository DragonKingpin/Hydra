package com.walnut.redstone.ether.s3.model;

import java.util.function.Function;

import com.walnut.redstone.ether.s3.error.S3ErrorCode;
import com.walnut.redstone.ether.s3.error.S3ProtocolException;

public final class S3ObjectRequest {
    public final String bucket;
    public final String key;
    public final String range;
    public final S3Conditions conditions;
    public final boolean checksum;
    public final boolean attributes;
    public final Function<String, String> headers;

    public S3ObjectRequest( String bucket, String key, Function<String, String> headers ) {
        this( bucket, key, headers, false );
    }

    public S3ObjectRequest( String bucket, String key, Function<String, String> headers, boolean attributes ) {
        this.attributes = attributes;
        this.bucket = bucket;
        this.key = key;
        this.headers = headers;
        this.range = headers.apply( "Range" );
        this.conditions = new S3Conditions( headers, "" );
        String mode = headers.apply( "x-amz-checksum-mode" );
        if ( mode != null && !"ENABLED".equals( mode ) ) {
            throw new S3ProtocolException( S3ErrorCode.INVALID_ARGUMENT, "Invalid checksum mode." );
        }
        this.checksum = mode != null;
    }

    public static void checkVersion( String version ) {
        if ( version != null && !"null".equals( version ) ) {
            throw new S3ProtocolException( S3ErrorCode.NO_SUCH_VERSION, "Unknown object version." );
        }
    }
}
