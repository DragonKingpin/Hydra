package com.pinecone.hydra.storage.transaction;

import com.pinecone.framework.system.prototype.Pinenut;

/** A provider-owned, typed participant in a storage transaction. */
public interface StorageExtension<T extends Pinenut> extends Pinenut {
}
