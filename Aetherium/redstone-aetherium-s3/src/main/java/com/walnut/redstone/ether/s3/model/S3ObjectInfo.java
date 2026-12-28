package com.walnut.redstone.ether.s3.model;

import java.time.LocalDateTime;

import com.pinecone.framework.system.prototype.Pinenut;

public class S3ObjectInfo implements Pinenut {
    protected String key;
    protected String name;
    protected Long size;
    protected String etag;
    private S3Checksums checksums;

    private String checksumAlgorithm = "SHA256";
    private String checksumType = "FULL_OBJECT";
    private String checksumValue;

    public void applyPublicationAttribute( String attribute ) {
        if ( attribute == null ) {
            return;
        }
        String[] values = attribute.split( ":" );
        if ( values.length == 4 && this.checksums.value( "SHA256" ).equals( values[0] )
                && S3Checksums.SUPPORTED.contains( values[1] )
                && ( "FULL_OBJECT".equals( values[2] ) || "COMPOSITE".equals( values[2] ) )
                && values[3].matches( "[A-Za-z0-9+/]+=*(?:-[0-9]+)?" ) ) {
            this.checksumAlgorithm = values[1];
            this.checksumType = values[2];
            this.checksumValue = values[3];
        }
    }

    public String checksumAlgorithm() {
        return this.checksumAlgorithm;
    }

    public String checksumType() {
        return this.checksumType;
    }

    public String checksumValue() {
        return this.checksumValue == null ? this.checksums.value( "SHA256" ) : this.checksumValue;
    }

    public S3Checksums getChecksums() {
        return this.checksums;
    }

    public void setChecksums( S3Checksums checksums ) {
        this.checksums = checksums;
    }

    protected String contentType;
    protected LocalDateTime lastModified;
    protected boolean folder;

    public String getKey() {
        return this.key;
    }

    public void setKey( String key ) {
        this.key = key;
    }

    public String getName() {
        return this.name;
    }

    public void setName( String name ) {
        this.name = name;
    }

    public Long getSize() {
        return this.size;
    }

    public void setSize( Long size ) {
        this.size = size;
    }

    public String getEtag() {
        return this.etag;
    }

    public void setEtag( String etag ) {
        this.etag = etag;
    }

    public String getContentType() {
        return this.contentType;
    }

    public void setContentType( String contentType ) {
        this.contentType = contentType;
    }

    public LocalDateTime getLastModified() {
        return this.lastModified;
    }

    public void setLastModified( LocalDateTime lastModified ) {
        this.lastModified = lastModified;
    }

    public boolean isFolder() {
        return this.folder;
    }

    public void setFolder( boolean folder ) {
        this.folder = folder;
    }
}


