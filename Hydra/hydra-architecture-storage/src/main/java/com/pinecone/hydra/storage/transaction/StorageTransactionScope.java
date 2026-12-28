package com.pinecone.hydra.storage.transaction;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.hydra.storage.file.source.FileManipulator;
import com.pinecone.hydra.storage.transaction.source.BucketLifecycleManipulator;
import com.pinecone.hydra.storage.transaction.source.DirectCapacityManipulator;
import com.pinecone.hydra.storage.transaction.source.FatCompositionManipulator;
import com.pinecone.hydra.storage.transaction.source.FileCompositionManipulator;
import com.pinecone.hydra.storage.transaction.source.FileNamespaceManipulator;
import com.pinecone.hydra.storage.transaction.source.FileReclaimManipulator;
import com.pinecone.hydra.storage.transaction.source.JournalHandoffManipulator;
import com.pinecone.hydra.storage.transaction.source.JournalReplayManipulator;
import com.pinecone.hydra.storage.transaction.source.StorageRecoveryManipulator;

/** All participants share the transaction that owns the file and bucket locks. */
public interface StorageTransactionScope extends Pinenut {

    FileManipulator files();

    BucketLifecycleManipulator lifecycle();

    FatCompositionManipulator fat();

    FileCompositionManipulator composition();

    FileNamespaceManipulator namespace();

    JournalReplayManipulator replay();

    JournalHandoffManipulator handoff();

    FileReclaimManipulator reclaim();

    StorageRecoveryManipulator recovery();

    DirectCapacityManipulator capacity();

    <T extends Pinenut> T extension( StorageExtension<T> extension );

    default void requireOne( int affected ) {
        if ( affected != 1 ) {
            throw new IllegalStateException( "Storage ownership changed." );
        }
    }
}
