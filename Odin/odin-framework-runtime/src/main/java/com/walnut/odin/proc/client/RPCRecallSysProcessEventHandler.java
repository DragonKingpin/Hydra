package com.walnut.odin.proc.client;

import com.walnut.odin.proc.RemoteProcessManagerNode;

/** Compatibility entry point for callers installing the original Husky handler. */
@Deprecated
public class RPCRecallSysProcessEventHandler extends RemoteProcessEventHandler {

    public RPCRecallSysProcessEventHandler( long nClientId, RemoteProcessManagerNode node, SlaveProcessLifecycleIface iface ) {
        super( nClientId, node, iface::reportProcessTerminated );
    }

    public RPCRecallSysProcessEventHandler( RemoteProcessManagerNode node, SlaveProcessLifecycleIface iface ) {
        super( node, iface::reportProcessTerminated );
    }
}
