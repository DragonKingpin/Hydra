package com.pinecone.hydra.storage.file;

import java.util.List;

import com.pinecone.hydra.storage.bucket.DeprecatedBucketIdentifiers;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.StorageConfig;
import com.pinecone.hydra.storage.file.reparse.UofsSymbolicResolveConfig;

public interface FileSystemConfig extends StorageConfig {
    String getVersionSignature();

    Number getChunkSize();

    GUID getLocalhostGUID();

    Number getmTinyFileStripSizing();

    long getPathQueryExpiryTimeHotMil();

    boolean isJournalEnabled();

    boolean isJournalAutoRecoveryEnabled();

    @SuppressWarnings("removal")
    default DeprecatedBucketIdentifiers getDeprecatedBucketIdentifiers() {
        return new DeprecatedBucketIdentifiers( List.of() );
    }

    default ReclaimPolicy getReclaimPolicy() {
        return ReclaimPolicy.DEFAULT;
    }

    default int getSymbolicReparseMaxDepth() {
        return UofsSymbolicResolveConfig.DefaultMaxDepth;
    }

    default int getRemoveAsyncThreshold() {
        return 32;
    }
}
