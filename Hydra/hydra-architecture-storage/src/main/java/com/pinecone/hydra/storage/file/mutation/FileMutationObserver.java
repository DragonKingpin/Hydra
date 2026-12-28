package com.pinecone.hydra.storage.file.mutation;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.transaction.StorageTransactionScope;

/** Filesystem-local observer. The lease spans the first destructive operation through close, including failures. */
public interface FileMutationObserver extends Pinenut {
    interface Mutation extends AutoCloseable {
        @Override
        void close();
    }

    Mutation NONE = () -> {
    };
    FileMutationObserver DISABLED = node -> NONE;

    Mutation beforeMutation( ElementNode node );

    /** Called under the bucket row lock. Reject active provider work before changing state. */
    default void checkBucketIdle( StorageTransactionScope scope, GUID bucketGuid ) {
    }

    /** The provider still has access to file and mount ownership at this point. */
    default void clearBucketMetadata( GUID bucketGuid ) {
    }

    /** Prevent old handles from writing through a transition, including failed changes. */
    default Mutation changingMount( GUID guid ) {
        return NONE;
    }
}
