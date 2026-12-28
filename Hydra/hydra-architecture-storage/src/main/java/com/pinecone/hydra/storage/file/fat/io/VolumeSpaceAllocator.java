package com.pinecone.hydra.storage.file.fat.io;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;

public interface VolumeSpaceAllocator extends Pinenut {
    // Called only after the location is visible in FAT, or the write has stopped.
    default void finish( GUID volumeGuid, long offset, long lengthBytes ) {
    }

    long allocate( GUID volumeGuid, long lengthBytes );
}
