package com.pinecone.hydra.storage.transaction.source;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.projection.ChunkExtent;
import java.util.List;

public interface FatCompositionManipulator extends Pinenut {

    int promoteDetached( GUID file, GUID bucket, long size );

    int consumeSegment( String segment, GUID file );

    List<ChunkExtent> readChunks( GUID file, GUID bucket );

    int rebindChunks( GUID target, long indexDelta, long offsetDelta, GUID file, GUID bucket );

    int deleteSourceFile( GUID file, GUID bucket );

    int deleteSourceNode( GUID file, GUID bucket );

    int consumeReserved( String segment, GUID file );

    int publishSize( long size, long checksum, long crc, GUID file );
}
