package com.pinecone.hydra.storage.transaction.source;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;

public interface BucketLifecycleManipulator extends Pinenut {

    Integer activeJournal( GUID bucket );

    Integer stagedSegments( GUID bucket );

    Integer pendingReclaims( GUID bucket );

    Integer pendingReservations( GUID bucket );

    Integer activeTransfers( GUID bucket );

    String lockStatus( GUID bucket );

    String lockTaskOwner( GUID bucket, String marker );

    int supersedeTask( String replacement, GUID bucket, String operation, String marker );

    int admitTask( String marker, GUID task, GUID bucket, String operation );

    int changeStatus( String status, GUID bucket, String expected );

    int finishTask( long done, long total, GUID task, GUID bucket, String marker );

    String lockVolumeStatus( GUID bucket, GUID volume );

    Integer failedTask( GUID bucket, String operation, String marker );

    Long reservationCount( GUID volume );
}
