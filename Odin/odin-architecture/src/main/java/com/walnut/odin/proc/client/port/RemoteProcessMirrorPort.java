package com.walnut.odin.proc.client.port;

import com.pinecone.hydra.proc.UProcess;
import com.walnut.odin.proc.entity.RemoteVitalizationResponse;

/** Optional: client-initiated mirror registration and synchronous pre-start confirmation. */
public interface RemoteProcessMirrorPort {

    void reportProcessMirror( UProcess process );

    String confirmProcessCreated( RemoteVitalizationResponse response );
}
