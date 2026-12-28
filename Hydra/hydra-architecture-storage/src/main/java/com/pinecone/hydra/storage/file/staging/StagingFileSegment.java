package com.pinecone.hydra.storage.file.staging;

import java.nio.file.Path;

/** A private immutable extent, never part of the published file's index. */
public final class StagingFileSegment {
    public final String guid;
    public final String file;
    public final Path   storage;
    public final String identity;
    public final long   offset;
    public final long   length;
    public final String status;

    public StagingFileSegment( String guid, String file, String key, String identity,
                               long offset, long length, String status ) {
        this.guid = guid;
        this.file = file;
        if ( key == null ) {
            this.storage = null;
        }
        else {
            this.storage = Path.of( key );
        }
        this.identity = identity;
        this.offset = offset;
        this.length = length;
        this.status = status;
    }
}
