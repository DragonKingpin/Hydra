package com.walnut.redstone.ether.s3.codec;

import com.walnut.redstone.ether.s3.error.S3ErrorCode;
import com.walnut.redstone.ether.s3.error.S3ProtocolException;
import org.w3c.dom.Element;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class S3MultipartManifest {
    public final int number;
    public final String etag;
    public final String checksum;

    private static S3ProtocolException invalid() {
        return new S3ProtocolException( S3ErrorCode.MALFORMED_XML, "Invalid completion manifest." );
    }

    private S3MultipartManifest( Element part, String algorithm ) {
        if ( !"Part".equals( part.getLocalName() ) ) {
            throw invalid();
        }
        Map<String, String> values = new HashMap<>();
        for ( Element item : S3ObjectXml.children( part ) ) {
            String tag = item.getLocalName();
            if ( !( "ETag".equals( tag ) || "PartNumber".equals( tag )
                    || ( algorithm != null && tag.equals( "Checksum" + algorithm ) ) )
                    || !S3ObjectXml.children( item ).isEmpty() || values.put( tag, item.getTextContent().trim() ) != null ) {
                throw invalid();
            }
        }
        String text = values.getOrDefault( "PartNumber", "" );
        if ( !text.matches( "[0-9]{1,5}" ) || !values.containsKey( "ETag" ) ) {
            throw invalid();
        }
        this.number = Integer.parseInt( text );
        if ( this.number < 1 || this.number > 10000 ) {
            throw new S3ProtocolException( S3ErrorCode.INVALID_PART, "Invalid part number." );
        }
        String tag = values.get( "ETag" );
        this.etag = tag.startsWith( "\"" ) ? tag : "\"" + tag + "\"";
        this.checksum = values.get( "Checksum" + algorithm );
    }

    public static List<S3MultipartManifest> parse( byte[] data, String algorithm ) {
        Element root;
        try {
            root = new S3ObjectXml().parse( data );
        }
        catch ( S3ProtocolException e ) {
            throw invalid();
        }
        if ( !"CompleteMultipartUpload".equals( root.getLocalName() ) ) {
            throw invalid();
        }
        List<S3MultipartManifest> result = new ArrayList<>();
        int last = 0;
        for ( Element part : S3ObjectXml.children( root ) ) {
            S3MultipartManifest item = new S3MultipartManifest( part, algorithm );
            if ( item.number <= last ) {
                throw new S3ProtocolException( S3ErrorCode.INVALID_PART_ORDER, "Part numbers must increase." );
            }
            last = item.number;
            result.add( item );
        }
        if ( result.isEmpty() ) {
            throw invalid();
        }
        return result;
    }
}
