package com.pinecone.hydra.storage.transaction.source;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.projection.ReservationCursor;
import com.pinecone.hydra.storage.transaction.projection.ReservationOwner;
import com.pinecone.hydra.storage.transaction.projection.VolumeUsage;
import java.util.List;

public interface DirectCapacityManipulator extends Pinenut {

    VolumeUsage lockUsage( GUID volume );

    Long reservedBytes( GUID volume );

    Integer occupied( GUID file, String key, GUID volume );

    int reserve( GUID reservation, GUID volume, GUID file, GUID chunk, String key, long length );

    int recordGrowth( String event, long bytes, GUID volume );

    int commitUsage( long bytes, GUID volume );

    int commitPhysicalUsage( long bytes, GUID volume );

    Long committedBytes( GUID volume );

    ReservationOwner lockOwner( GUID reservation, GUID volume );

    Long publishedLength( GUID reservation );

    int consume( GUID reservation );

    Integer locationExists( GUID volume, String key, GUID reservation );

    int review( GUID reservation );

    int discard( GUID reservation, GUID volume, String key );

    String owner( GUID location, GUID volume, String key, GUID chunk, long length );

    int unlink( GUID location, GUID volume, GUID chunk, String key, long length );

    int rollbackItem( GUID journal, GUID location );

    int cancel( GUID reservation, GUID volume, String file, GUID chunk, String key, long length );

    Integer exists( GUID reservation );

    Long publishedBytes( GUID volume );

    Integer pending( GUID volume );

    List<ReservationCursor> page( long after );

    List<ReservationCursor> expired( int seconds );

    int touch( GUID reservation );
}
