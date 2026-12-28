package com.pinecone.hydra.storage.transaction.projection;

import com.pinecone.framework.util.id.GUID;

public final class ReservationCursor {
    public final long mnId;
    public final GUID mGuid;
    public final GUID mVolume;

    public ReservationCursor( long mnId, GUID mGuid, GUID mVolume ) {
        this.mnId = mnId;
        this.mGuid = mGuid;
        this.mVolume = mVolume;
    }
}
