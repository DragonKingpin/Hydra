package com.pinecone.hydra.storage.transaction;

import com.pinecone.framework.system.prototype.Pinenut;

/** One independent storage operation. Do not retain the scope after the callback returns. */
@FunctionalInterface
public interface StorageTransaction<T> extends Pinenut {
    T execute( StorageTransactionScope scope );
}
