package com.pinecone.hydra.storage.transaction.projection;

public final class ChunkExtent {
    public final long mnIndex;
    public final long mnOffset;
    public final long mnSize;
    public final long mnChecksum;
    public final long mnCrc;

    public ChunkExtent( long mnIndex, long mnOffset, long mnSize, long mnChecksum, long mnCrc ) {
        this.mnIndex = mnIndex;
        this.mnOffset = mnOffset;
        this.mnSize = mnSize;
        this.mnChecksum = mnChecksum;
        this.mnCrc = mnCrc;
    }
}
