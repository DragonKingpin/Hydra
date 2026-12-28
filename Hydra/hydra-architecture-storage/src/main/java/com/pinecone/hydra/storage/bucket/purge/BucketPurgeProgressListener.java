package com.pinecone.hydra.storage.bucket.purge;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;

public interface BucketPurgeProgressListener extends Pinenut {
    default GUID taskGuid() {
        return null;
    }

    void onProgress( BucketPurgeProgress progress );
}
