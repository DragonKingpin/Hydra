package com.pinecone.hydra.storage;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/** For native roots only. Relative object keys and KOM paths use separate resolvers. */
public final class StorageRoot {
    private StorageRoot() {
    }

    public static Path requireAbsolute( String szValue, String szField ) {
        if ( szValue != null && !szValue.isBlank() ) {
            try {
                Path path = Path.of( szValue );
                if ( path.isAbsolute() ) {
                    return path;
                }
            }
            catch ( InvalidPathException invalid ) {
                throw new IllegalArgumentException( szField + " is not a valid native path." );
            }
        }
        throw new IllegalArgumentException( szField + " requires an absolute native path." );
    }
}
