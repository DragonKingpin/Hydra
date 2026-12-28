package com.pinecone.hydra.storage.transaction.source;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.projection.ReclaimCandidate;
import java.util.List;

public interface FileReclaimManipulator extends Pinenut {

    int stage( String id, GUID bucket, GUID file, int hours );

    int publishStage( GUID file, GUID bucket );

    int retire( String id, GUID bucket, GUID file, GUID operation, String reason );

    int expireLeases();

    int resumeStaging();

    Long highWater();

    List<ReclaimCandidate> due( long after, long through, int limit );

    int claim( String token, int seconds, GUID file, boolean abandoned );

    GUID owner( GUID file, String token );

    int defer( int seconds, GUID file, String token );

    int retry( int attempts, int seconds, String error, GUID file, String token );

    Long lockClaim( GUID file, String token );

    Integer lockStaged( GUID bucket, GUID file );

    Integer conflictingOwner( GUID file, GUID bucket );

    int review( GUID file, String token );

    int finish( GUID file, String token );
}
