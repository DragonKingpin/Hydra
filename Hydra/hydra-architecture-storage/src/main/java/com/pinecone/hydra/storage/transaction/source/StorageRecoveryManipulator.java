package com.pinecone.hydra.storage.transaction.source;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.projection.ReservationState;
import java.util.List;

public interface StorageRecoveryManipulator extends Pinenut {

    Integer checkReclaims();

    Integer checkReservations();

    Integer checkSegments();

    Long highOffset( GUID volume );

    Boolean needsRecovery();

    List<GUID> detachedFiles();

    List<GUID> orphanIntents();

    List<ReservationState> reservations();

    List<GUID> overdrawnVolumes();
}
