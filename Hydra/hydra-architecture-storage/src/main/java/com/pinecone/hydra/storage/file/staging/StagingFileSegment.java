package com.pinecone.hydra.storage.file.staging;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;

/** A private immutable extent, never part of the published file's index. */
public final class StagingFileSegment {
    public final String guid;
    public final String file;
    public final Path   storage;
    public final String identity;
    public final long   offset;
    public final long   length;
    public final String status;

    public StagingFileSegment( ResultSet row ) throws SQLException {
        this.guid = row.getString( "guid" );
        this.file = row.getString( "file_guid" );
        String key = row.getString( "storage_key" );
        if ( key == null ) {
            this.storage = null;
        }
        else {
            this.storage = Path.of( key );
        }
        this.identity = row.getString( "storage_identity" );
        this.offset = row.getLong( "offset_bytes" );
        this.length = row.getLong( "length_bytes" );
        this.status = row.getString( "status" );
    }
}
