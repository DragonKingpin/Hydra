package com.walnut.redstone.ether.s3.codec;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import com.pinecone.framework.system.prototype.Pinenut;
import com.walnut.redstone.ether.s3.error.S3ErrorCode;
import com.walnut.redstone.ether.s3.error.S3ProtocolException;
import com.walnut.redstone.ether.s3.model.S3BucketInfo;
import com.walnut.redstone.ether.s3.model.S3ListBucketResult;
import com.walnut.redstone.ether.s3.model.S3ListObjectsV2Result;
import com.walnut.redstone.ether.s3.model.S3ObjectInfo;

public class S3XmlCodec implements Pinenut {
    public String listBuckets( List<S3BucketInfo> buckets ) {
        StringBuilder builder = this.begin( "ListAllMyBucketsResult" );
        builder.append( "<Buckets>" );
        if ( buckets != null ) {
            for ( S3BucketInfo bucket : buckets ) {
                builder.append( "<Bucket>" )
                        .append( this.element( "Name", bucket.getBucketName() ) )
                        .append( this.element( "CreationDate", this.time( bucket.getCreationDate() ) ) )
                        .append( "</Bucket>" );
            }
        }
        builder.append( "</Buckets>" );
        return this.end( builder, "ListAllMyBucketsResult" );
    }

    public String listObjectsV2( S3ListObjectsV2Result page ) {
        boolean url = "url".equals( page.getEncodingType() );
        StringBuilder xml = new StringBuilder( "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" );
        xml.append( "<ListBucketResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">" )
                .append( this.element( "Name", page.getBucketName() ) )
                .append( this.element( "Prefix", this.encode( page.getPrefix(), url ) ) )
                .append( this.element( "MaxKeys", Integer.toString( page.getMaxKeys() ) ) )
                .append( this.element( "KeyCount", Integer.toString( page.getCommonPrefixes().size() + page.getObjects().size() ) ) )
                .append( this.element( "IsTruncated", Boolean.toString( page.isTruncated() ) ) );
        if ( url ) {
            xml.append( this.element( "EncodingType", "url" ) );
        }
        if ( page.getDelimiter() != null ) {
            xml.append( this.element( "Delimiter", this.encode( page.getDelimiter(), url ) ) );
        }
        if ( page.getContinuationToken() != null ) {
            xml.append( this.element( "ContinuationToken", page.getContinuationToken() ) );
        }
        if ( page.isTruncated() ) {
            xml.append( this.element( "NextContinuationToken", page.getNextContinuationToken() ) );
        }
        this.appendEntries( xml, page.getObjects(), page.getCommonPrefixes(), url );
        return this.end( xml, "ListBucketResult" );
    }

    private String encode( String value, boolean url ) {
        return url ? URLEncoder.encode( value, StandardCharsets.UTF_8 )
                .replace( "+", "%20" ).replace( "*", "%2A" ).replace( "%7E", "~" ) : value;
    }

    private void appendEntries( StringBuilder xml, List<S3ObjectInfo> objects,
                                List<String> prefixes, boolean url ) {
        for ( S3ObjectInfo object : objects ) {
            xml.append( "<Contents>" )
                    .append( this.element( "Key", this.encode( object.getKey(), url ) ) )
                    .append( object.getLastModified() == null ? "" : this.element( "LastModified", this.time( object.getLastModified() ) ) )
                    .append( object.getEtag() == null ? "" : this.element( "ETag", object.getEtag() ) )
                    .append( this.element( "Size", Long.toString( object.getSize() ) ) )
                    .append( "<StorageClass>STANDARD</StorageClass></Contents>" );
        }
        for ( String prefix : prefixes ) {
            xml.append( "<CommonPrefixes>" ).append( this.element( "Prefix", this.encode( prefix, url ) ) )
                    .append( "</CommonPrefixes>" );
        }
    }

    public String listObjects( S3ListBucketResult result ) {
        boolean url = "url".equals( result.getEncodingType() );
        StringBuilder builder = this.begin( "ListBucketResult" );
        builder.append( this.element( "Name", result.getBucketName() ) )
                .append( this.element( "Prefix", this.encode( result.getPrefix(), url ) ) )
                .append( this.element( "Marker", result.getMarker() == null ? "" : this.encode( result.getMarker(), url ) ) )
                .append( this.element( "MaxKeys", String.valueOf( result.getMaxKeys() ) ) )
                .append( this.element( "IsTruncated", String.valueOf( result.isTruncated() ) ) );
        if ( url ) {
            builder.append( this.element( "EncodingType", "url" ) );
        }
        if ( result.getDelimiter() != null ) {
            builder.append( this.element( "Delimiter", this.encode( result.getDelimiter(), url ) ) );
        }
        if ( result.getNextMarker() != null ) {
            builder.append( this.element( "NextMarker", this.encode( result.getNextMarker(), url ) ) );
        }
        this.appendEntries( builder, result.getObjects(), result.getCommonPrefixes(), url );
        return this.end( builder, "ListBucketResult" );
    }

    public String error( S3ProtocolException exception, String requestPath ) {
        StringBuilder builder = this.begin( "Error" );
        builder.append( this.element( "Code", exception.getErrorCode().getCode() ) )
                .append( this.element( "Message", exception.getMessage() ) )
                .append( this.element( "Resource", exception.getResource() == null ? requestPath : exception.getResource() ) );
        return this.end( builder, "Error" );
    }

    public String error( S3ErrorCode code, String message, String requestPath ) {
        return this.error( new S3ProtocolException( code, message, requestPath ), requestPath );
    }

    protected StringBuilder begin( String root ) {
        return new StringBuilder()
                .append( "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" )
                .append( "<" ).append( root ).append( ">" );
    }

    protected String end( StringBuilder builder, String root ) {
        return builder.append( "</" ).append( root ).append( ">" ).toString();
    }

    public String element( String name, String value ) {
        return "<" + name + ">" + this.escape( value ) + "</" + name + ">";
    }

    public String time( LocalDateTime value ) {
        if ( value == null ) {
            return "";
        }
        return DateTimeFormatter.ISO_INSTANT.format( value.atZone( ZoneId.systemDefault() ).toInstant() );
    }

    protected String escape( String value ) {
        String ret = value == null ? "" : value;
        return ret.replace( "&", "&amp;" )
                .replace( "<", "&lt;" )
                .replace( ">", "&gt;" )
                .replace( "\"", "&quot;" )
                .replace( "'", "&apos;" );
    }
}
