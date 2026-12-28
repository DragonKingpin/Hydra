package com.walnut.redstone.ether.s3.codec;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

import com.walnut.redstone.ether.s3.error.S3ErrorCode;
import com.walnut.redstone.ether.s3.error.S3ProtocolException;
import com.walnut.redstone.ether.s3.model.S3Checksums;
import com.walnut.redstone.ether.s3.model.S3ObjectInfo;
import com.walnut.redstone.ether.s3.model.S3ObjectRequest;

public final class S3ObjectXml extends S3XmlCodec {
    private static final String XMLNS = " xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\"";
    private static final int MAX_DELETE_BYTES = 4 * 1024 * 1024;

    public String document( String root, String body ) {
        return "<" + root + XMLNS + ">" + body + "</" + root + ">";
    }

    public String copyResult( S3ObjectInfo info, String checksum ) {
        return this.document( "CopyObjectResult", this.element( "ETag", info.getEtag() )
                + this.element( "LastModified", this.time( info.getLastModified() ) )
                + ( checksum == null ? "" : this.element( "Checksum" + checksum, info.getChecksums().value( checksum ) ) ) );
    }

    public static Set<String> attributeFields( String selection ) {
        Set<String> fields = new HashSet<>();
        if ( selection != null ) {
            Arrays.stream( selection.split( ",", -1 ) ).map( String::trim ).forEach( fields::add );
        }
        if ( fields.isEmpty() || !Set.of( "ETag", "Checksum", "ObjectSize", "StorageClass" ).containsAll( fields ) ) {
            throw new S3ProtocolException( S3ErrorCode.INVALID_ARGUMENT, "Missing or unsupported attribute selection." );
        }
        return fields;
    }

    public String attributes( S3ObjectInfo info, String selection ) {
        Set<String> fields = attributeFields( selection );
        StringBuilder xml = new StringBuilder();
        if ( fields.contains( "ETag" ) ) {
            xml.append( this.element( "ETag", info.getEtag() ) );
        }
        if ( fields.contains( "Checksum" ) ) {
            xml.append( "<Checksum>" ).append( this.element( "Checksum" + info.checksumAlgorithm(), info.checksumValue() ) )
                    .append( this.element( "ChecksumType", info.checksumType() ) ).append( "</Checksum>" );
        }
        if ( fields.contains( "ObjectSize" ) ) {
            xml.append( this.element( "ObjectSize", info.getSize().toString() ) );
        }
        if ( fields.contains( "StorageClass" ) ) {
            xml.append( this.element( "StorageClass", "STANDARD" ) );
        }
        return this.document( "GetObjectAttributesResponse", xml.toString() );
    }

    private static S3ProtocolException malformed() {
        return new S3ProtocolException( S3ErrorCode.MALFORMED_XML, "Invalid DeleteObjects body." );
    }

    static List<Element> children( Element parent ) {
        List<Element> result = new ArrayList<>();
        for ( Node node = parent.getFirstChild(); node != null; node = node.getNextSibling() ) {
            if ( node instanceof Element ) {
                result.add( (Element) node );
            }
        }
        return result;
    }

    Element parse( byte[] data ) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware( true );
            factory.setFeature( XMLConstants.FEATURE_SECURE_PROCESSING, true );
            factory.setFeature( "http://apache.org/xml/features/disallow-doctype-decl", true );
            factory.setAttribute( XMLConstants.ACCESS_EXTERNAL_DTD, "" );
            factory.setAttribute( XMLConstants.ACCESS_EXTERNAL_SCHEMA, "" );
            factory.setExpandEntityReferences( false );
            return factory.newDocumentBuilder().parse( new ByteArrayInputStream( data ) ).getDocumentElement();
        }
        catch ( Exception ex ) {
            throw malformed();
        }
    }

    public String delete( InputStream body, Function<String, String> headers,
                          Consumer<String> delete ) throws java.io.IOException {
        byte[] data = body.readNBytes( MAX_DELETE_BYTES + 1 );
        if ( data.length > MAX_DELETE_BYTES ) {
            throw malformed();
        }
        S3Checksums.Accumulator digest = new S3Checksums.Accumulator();
        digest.write( data );
        String algorithm = digest.finish().verify( headers );
        if ( headers.apply( "Content-MD5" ) == null && algorithm == null ) {
            throw new S3ProtocolException( S3ErrorCode.MISSING_MD5, "DeleteObjects requires a body checksum." );
        }
        Element root = this.parse( data );
        if ( !"Delete".equals( root.getLocalName() ) ) {
            throw malformed();
        }
        boolean quiet = false;
        List<String> keys = new ArrayList<>();
        for ( Element child : children( root ) ) {
            if ( "Quiet".equals( child.getLocalName() ) ) {
                quiet = Boolean.parseBoolean( child.getTextContent().trim() );
                continue;
            }
            if ( !"Object".equals( child.getLocalName() ) || keys.size() >= 1000 ) {
                throw malformed();
            }
            String key = null;
            for ( Element item : children( child ) ) {
                if ( "Key".equals( item.getLocalName() ) && key == null && children( item ).isEmpty() ) {
                    key = item.getTextContent();
                }
                else if ( "VersionId".equals( item.getLocalName() ) ) {
                    S3ObjectRequest.checkVersion( item.getTextContent() );
                }
                else {
                    throw malformed();
                }
            }
            if ( key == null ) {
                throw malformed();
            }
            keys.add( key );
        }
        if ( keys.isEmpty() ) {
            throw malformed();
        }
        StringBuilder xml = new StringBuilder();
        for ( String key : keys ) {
            try {
                delete.accept( key );
                if ( !quiet ) {
                    xml.append( "<Deleted>" ).append( this.element( "Key", key ) ).append( "</Deleted>" );
                }
            }
            catch ( RuntimeException ex ) {
                S3ErrorCode error = ex instanceof S3ProtocolException
                        ? ( (S3ProtocolException) ex ).getErrorCode() : S3ErrorCode.INTERNAL_ERROR;
                xml.append( "<Error>" ).append( this.element( "Key", key ) ).append( this.element( "Code", error.getCode() ) )
                        .append( this.element( "Message", "Object could not be deleted." ) ).append( "</Error>" );
            }
        }
        return this.document( "DeleteResult", xml.toString() );
    }
}
