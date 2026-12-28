package com.pinecone.hydra.storage.transaction.projection;

import com.pinecone.framework.util.id.GUID;

public final class ReservationState {
    public final GUID mVolume;
    public final String mszKey;
    public final String mszStatus;
    public final boolean mbExpired;

    public ReservationState( GUID mVolume, String mszKey, String mszStatus, boolean mbExpired ) {
        this.mVolume = mVolume;
        this.mszKey = mszKey;
        this.mszStatus = mszStatus;
        this.mbExpired = mbExpired;
    }
}
