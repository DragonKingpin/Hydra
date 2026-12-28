package com.pinecone.hydra.storage.transaction.source;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.staging.StagingFileSegment;
import java.util.List;

public interface FileCompositionManipulator extends Pinenut {

    String binding( String operation, GUID bucket );

    int begin( String operation, GUID bucket, String path, String binding );

    String lockState( String operation, GUID bucket, String path );

    StagingFileSegment lastSegment( String operation, GUID bucket );

    int recordParents( String binding, String operation );

    int insertSegment(
            String segment, String operation, GUID bucket, String storage, GUID file, String key,
            String identity, long offset, long length, String status, int hours );

    StagingFileSegment segment( String operation, GUID bucket, String segment );

    int seal( String segment, String operation, GUID bucket );

    int reserve( String segment, String operation, GUID bucket );

    List<StagingFileSegment> segments( String operation, GUID bucket, boolean reserved );

    int claimPublication( String receipt, String operation );

    int recordAttribute( String attribute, String operation );

    String externalAttribute( GUID bucket, GUID file, String path );

    String fileAttribute( GUID file );

    int commitPublication( GUID file, String operation, String expected );

    String publicationProof( String operation, GUID bucket, String path );

    int releaseReservations( String operation );

    int deleteSegment( String segment, String operation );

    int abort( String operation );
}
