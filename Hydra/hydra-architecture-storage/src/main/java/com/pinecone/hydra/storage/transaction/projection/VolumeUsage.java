package com.pinecone.hydra.storage.transaction.projection;

public final class VolumeUsage {
    public final long mnSize;
    public final long mnCommitted;

    public VolumeUsage( long mnSize, long mnCommitted ) {
        this.mnSize = mnSize;
        this.mnCommitted = mnCommitted;
    }
}
