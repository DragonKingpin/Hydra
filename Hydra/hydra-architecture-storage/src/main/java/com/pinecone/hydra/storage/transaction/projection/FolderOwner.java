package com.pinecone.hydra.storage.transaction.projection;

public final class FolderOwner {
    public final String mszParent;
    public final String mszLink;
    public final String mszBucket;
    public final String mszTag;
    public final String mszTagGuid;

    public FolderOwner( String mszParent, String mszLink, String mszBucket, String mszTag, String mszTagGuid ) {
        this.mszParent = mszParent;
        this.mszLink = mszLink;
        this.mszBucket = mszBucket;
        this.mszTag = mszTag;
        this.mszTagGuid = mszTagGuid;
    }
}
