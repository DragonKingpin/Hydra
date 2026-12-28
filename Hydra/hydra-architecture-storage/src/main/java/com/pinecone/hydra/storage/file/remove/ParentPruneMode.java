package com.pinecone.hydra.storage.file.remove;

/** Direction is always upward, and only after a successful unlink. */
public enum ParentPruneMode {
    KEEP,
    PRUNE_EMPTY
}
