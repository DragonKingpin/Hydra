package com.pinecone.hydra.storage.volume;

import java.io.IOException;

public final class VolumeCapacityException extends IOException {
    public VolumeCapacityException() {
        super( "Direct object volume capacity exceeded." );
    }
}
