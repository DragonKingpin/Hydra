package com.pinecone.hydra.storage.transaction.source;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;
import java.util.List;

public interface JournalReplayManipulator extends Pinenut {

    int restoreImage( long size, long logical, long physical, long checksum, long crc, GUID file, GUID bucket );

    Integer hasSuccessor( GUID file, long after );

    int rollbackItems( GUID journal );

    int finish( String status, boolean commit, GUID journal, GUID file, GUID bucket, String expected );

    int removeLocation( GUID location, GUID chunk, GUID bucket );

    int removeChunk( GUID chunk, GUID bucket, GUID file );

    Long highWater();

    List<GUID> pending( long after, long through );

    int markBlocked( String error, GUID journal, String expected );
}
