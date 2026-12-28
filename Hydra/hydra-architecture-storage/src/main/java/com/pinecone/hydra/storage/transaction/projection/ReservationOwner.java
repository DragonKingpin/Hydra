package com.pinecone.hydra.storage.transaction.projection;

public final class ReservationOwner {
    public final String mszKey;
    public final String mszFile;

    public ReservationOwner( String mszKey, String mszFile ) {
        this.mszKey = mszKey;
        this.mszFile = mszFile;
    }
}
