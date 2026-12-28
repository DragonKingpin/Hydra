package com.walnut.odin.proc.client.transport.grpc;

import com.walnut.odin.proc.client.port.RemoteProcessEventPort;
import com.walnut.odin.proc.entity.RemoteTerminationReport;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.ProcessRuntimeMeta;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.RemoteProcessControlFrameType;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Pending writes survive stream replacement, not a host restart. No durable ACK exists on this wire. */
final class GrpcRemoteProcessEventPort implements RemoteProcessEventPort {

    private final GrpcRemoteProcessClientTransport mTransport;
    private final Map<String, ProcessRuntimeMeta>   mPending = new ConcurrentHashMap<>();

    GrpcRemoteProcessEventPort( GrpcRemoteProcessClientTransport transport ) {
        this.mTransport = transport;
    }

    @Override
    public void reportProcessTerminated( long nClientId, RemoteTerminationReport report ) {
        if ( nClientId != this.mTransport.getClientId() ) {
            throw new IllegalArgumentException( "Process belongs to a different control client." );
        }
        this.mPending.putIfAbsent( report.getPID(), GrpcRemoteProcessFrameMapper.terminal( report ) );
        this.mTransport.requestFlush();
    }

    void flush( GrpcRemoteProcessClientSession session ) {
        for ( ProcessRuntimeMeta meta : this.mPending.values() ) {
            session.send( session.frame( RemoteProcessControlFrameType.PROCESS_TERMINATED ).setProcessRuntimeMeta( meta ).build() );
            this.mPending.remove( meta.getPid(), meta );
        }
    }
}
