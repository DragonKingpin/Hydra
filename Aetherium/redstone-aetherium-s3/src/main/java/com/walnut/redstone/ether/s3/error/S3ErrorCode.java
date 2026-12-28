package com.walnut.redstone.ether.s3.error;

public enum S3ErrorCode {
    NO_SUCH_UPLOAD( "NoSuchUpload", 404 ),
    INVALID_PART( "InvalidPart", 400 ),
    INVALID_PART_ORDER( "InvalidPartOrder", 400 ),
    ENTITY_TOO_SMALL( "EntityTooSmall", 400 ),
    ENTITY_TOO_LARGE( "EntityTooLarge", 400 ),
    NO_SUCH_BUCKET( "NoSuchBucket", 404 ),
    NO_SUCH_KEY( "NoSuchKey", 404 ),
    INVALID_BUCKET_NAME( "InvalidBucketName", 400 ),
    PRECONDITION_FAILED( "PreconditionFailed", 412 ),
    NOT_IMPLEMENTED( "NotImplemented", 501 ),
    INVALID_ARGUMENT( "InvalidArgument", 400 ),
    NO_SUCH_VERSION( "NoSuchVersion", 404 ),
    BAD_DIGEST( "BadDigest", 400 ),
    INVALID_DIGEST( "InvalidDigest", 400 ),
    INCOMPLETE_BODY( "IncompleteBody", 400 ),
    MALFORMED_XML( "MalformedXML", 400 ),
    MISSING_MD5( "MissingContentMD5", 400 ),
    CONFLICT( "ConditionalRequestConflict", 409 ),
    INVALID_REQUEST( "InvalidRequest", 400 ),
    MISSING_CONTENT_LENGTH( "MissingContentLength", 411 ),
    INVALID_RANGE( "InvalidRange", 416 ),
    INSUFFICIENT_STORAGE( "InsufficientStorage", 507 ),
    SLOW_DOWN( "SlowDown", 503 ),
    INTERNAL_ERROR( "InternalError", 500 );

    protected final String code;
    protected final int statusCode;

    S3ErrorCode( String code, int statusCode ) {
        this.code = code;
        this.statusCode = statusCode;
    }

    public String getCode() {
        return this.code;
    }

    public int getStatusCode() {
        return this.statusCode;
    }
}

