package com.pinecone.hydra.storage.transaction.projection;

import java.sql.Timestamp;

public final class FolderEntry {
    public final String mszParent;
    public final String mszGuid;
    public final String mszLink;
    public final String mszFolder;
    public final String mszFile;
    public final Long mnSize;
    public final String mszBucket;
    public final Timestamp mModified;
    public final long mnId;

    public FolderEntry( String mszParent, String mszGuid, String mszLink, String mszFolder, String mszFile, Long mnSize,
            String mszBucket, Timestamp mModified, long mnId ) {
        this.mszParent = mszParent;
        this.mszGuid = mszGuid;
        this.mszLink = mszLink;
        this.mszFolder = mszFolder;
        this.mszFile = mszFile;
        this.mnSize = mnSize;
        this.mszBucket = mszBucket;
        this.mModified = mModified;
        this.mnId = mnId;
    }
}
