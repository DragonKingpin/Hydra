package com.pinecone.hydra.storage.transaction.source;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;

public interface JournalHandoffManipulator extends Pinenut {

    String lockName( GUID file, GUID bucket );

    Integer fileExists( GUID file );

    Integer linked( GUID file );

    String lockReason( GUID bucket, GUID file );

    Integer lockSegment( GUID bucket, String operation, GUID file );

    int expireSegment( GUID file, GUID bucket );

    int hold( String marker, GUID journal, GUID bucket, GUID file, String expected );

    Integer reserved( GUID file );

    Integer hasArtifacts( GUID file );

    int finishItems( GUID bucket, GUID file, String marker );

    int finishJournals( GUID bucket, GUID file, String marker );
}
