package com.walnut.redstone.ether.s3.model;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.function.Function;

import com.walnut.redstone.ether.s3.error.S3ErrorCode;
import com.walnut.redstone.ether.s3.error.S3ProtocolException;

/** The copy source uses GET preconditions but reports a failed condition as 412. */
public final class S3Conditions {
    public static final S3Conditions NONE = new S3Conditions( name -> null, "" );
    private final String match;
    private final String none;
    private final Instant modified;
    private final Instant unmodified;

    public S3Conditions( Function<String, String> headers, String prefix ) {
        this.match = headers.apply( prefix + "if-match" );
        this.none = headers.apply( prefix + "if-none-match" );
        this.modified = date( headers.apply( prefix + "if-modified-since" ) );
        this.unmodified = date( headers.apply( prefix + "if-unmodified-since" ) );
    }

    private static Instant date( String value ) {
        if ( value == null ) {
            return null;
        }
        try {
            return ZonedDateTime.parse( value, DateTimeFormatter.RFC_1123_DATE_TIME ).toInstant();
        }
        catch ( DateTimeParseException invalid ) {
            return null;
        }
    }

    private boolean matches( String value, S3ObjectInfo object, boolean weak ) {
        if ( object == null ) {
            return false;
        }
        if ( "*".equals( value.trim() ) ) {
            return true;
        }
        return Arrays.stream( value.split( "," ) ).map( String::trim )
                .map( tag -> weak && tag.startsWith( "W/" ) ? tag.substring( 2 ) : tag )
                .anyMatch( object.getEtag()::equals );
    }

    /** Existence and date predicates never require object bytes. */
    public boolean needsEntityTag() {
        return ( this.match != null && !"*".equals( this.match.trim() ) )
                || ( this.none != null && !"*".equals( this.none.trim() ) );
    }

    public boolean present() {
        return this.match != null || this.none != null || this.modified != null || this.unmodified != null;
    }

    public boolean notModified( S3ObjectInfo object ) {
        Instant time = object != null && object.getLastModified() != null
                ? object.getLastModified().withNano( 0 ).atZone( ZoneId.systemDefault() ).toInstant() : null;
        if ( this.match != null ? !this.matches( this.match, object, false )
                : time != null && this.unmodified != null && time.isAfter( this.unmodified ) ) {
            throw failed();
        }
        return this.none != null ? this.matches( this.none, object, true )
                : time != null && this.modified != null && !time.isAfter( this.modified );
    }

    public void require( S3ObjectInfo object ) {
        if ( this.notModified( object ) ) {
            throw failed();
        }
    }

    private static S3ProtocolException failed() {
        return new S3ProtocolException( S3ErrorCode.PRECONDITION_FAILED, "Object precondition failed." );
    }
}
