package com.pinecone.hydra.storage.transaction.projection;

import com.pinecone.framework.util.id.GUID;

public final class ReclaimCandidate {
    public final long mnId;
    public final GUID mFile;

    public ReclaimCandidate( long mnId, GUID mFile ) {
        this.mnId = mnId;
        this.mFile = mFile;
    }
}
