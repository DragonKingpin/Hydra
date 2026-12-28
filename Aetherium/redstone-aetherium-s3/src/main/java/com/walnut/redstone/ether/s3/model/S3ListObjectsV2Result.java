package com.walnut.redstone.ether.s3.model;

import java.util.ArrayList;
import java.util.List;

public class S3ListObjectsV2Result extends S3ListBucketResult {
    private final List<String> commonPrefixes = new ArrayList<>();
    private String continuationToken;
    protected String nextContinuationToken;

    public List<String> getCommonPrefixes() {
        return this.commonPrefixes;
    }

    public String getContinuationToken() {
        return this.continuationToken;
    }

    public void setContinuationToken( String value ) {
        this.continuationToken = value;
    }

    public String getNextContinuationToken() {
        return this.nextContinuationToken;
    }

    public void setNextContinuationToken( String nextContinuationToken ) {
        this.nextContinuationToken = nextContinuationToken;
    }
}

