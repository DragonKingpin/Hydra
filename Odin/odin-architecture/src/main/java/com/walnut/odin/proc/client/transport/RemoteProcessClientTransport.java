package com.walnut.odin.proc.client.transport;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.hydra.proc.ProcessManager;
import com.walnut.odin.proc.RemoteProcessServiceRPCException;
import com.walnut.odin.proc.client.RemoteProcessClientStateSynchronizedHandler;
import com.walnut.odin.proc.client.RemoteProcessCommandHandler;
import com.walnut.odin.proc.client.port.RemoteProcessEventPort;
import com.walnut.odin.proc.server.transport.RemoteProcessControlTransportType;

public interface RemoteProcessClientTransport extends Pinenut {

    long getClientId();

    RemoteProcessControlTransportType transportType();

    boolean isReady();

    void connect(
            RemoteProcessCommandHandler commands, ProcessManager manager, RemoteProcessClientStateSynchronizedHandler listener
    ) throws RemoteProcessServiceRPCException;

    RemoteProcessEventPort events();

    void disconnect();
}
