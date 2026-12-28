package com.walnut.odin.conduct.transport.grpc;

import com.walnut.odin.conduct.RegimentException;
import com.walnut.odin.conduct.entity.RegimentJoinRequest;
import com.walnut.odin.conduct.entity.RegimentJoinResponse;
import com.walnut.odin.conduct.port.ProcessorLifecyclePort;
import com.walnut.odin.proc.client.transport.grpc.GrpcRemoteProcessClientTransport;
import com.walnut.odin.proc.server.transport.grpc.legionary.ProcessorLifecycleGrpc;

import java.util.concurrent.TimeUnit;

public final class GrpcProcessorLifecyclePort implements ProcessorLifecyclePort {

    private final GrpcRemoteProcessClientTransport mTransport;

    public GrpcProcessorLifecyclePort( GrpcRemoteProcessClientTransport transport ) {
        this.mTransport = transport;
    }

    @Override
    public RegimentJoinResponse joinRegiment( RegimentJoinRequest request ) throws RegimentException {
        if ( request.getClientId() != this.mTransport.getClientId() ) {
            throw new RegimentException( "Registration and control client IDs differ." );
        }
        try {
            com.walnut.odin.proc.server.transport.grpc.legionary.RegimentJoinRequest.Builder wire =
                    com.walnut.odin.proc.server.transport.grpc.legionary.RegimentJoinRequest.newBuilder()
                            .setNodeName( request.getNodeName() ).setClientId( request.getClientId() );
            if ( request.getMetadata() != null ) {
                wire.putAllMetadata( request.getMetadata() );
            }
            com.walnut.odin.proc.server.transport.grpc.legionary.RegimentJoinResponse result =
                    ProcessorLifecycleGrpc.newBlockingStub( this.mTransport.readyChannel() )
                            .withDeadlineAfter( this.mTransport.joinTimeoutMillis(), TimeUnit.MILLISECONDS ).joinRegiment( wire.build() );
            if ( result.getErrorMsg().isEmpty() && result.getControlClientId() != request.getClientId() ) {
                throw new RegimentException( "Unexpected registration client ID." );
            }
            RegimentJoinResponse response = new RegimentJoinResponse();
            response.setGuid( result.getGuid() );
            response.setName( result.getName() );
            response.setClusterPath( result.getClusterPath() );
            response.setClusterName( result.getClusterName() );
            response.setControlClientId( result.getControlClientId() );
            response.setPriority( result.getPriority() );
            response.setQueueName( result.getQueueName() );
            response.setQueueMaxCapacity( result.getQueueMaxCapacity() );
            response.setQueueMinCapacity( result.getQueueMinCapacity() );
            response.setQueueRuntimeInstanceCapacity( result.getQueueRuntimeInstanceCapacity() );
            response.setErrorMsg( result.getErrorMsg() );
            return response;
        }
        catch ( RuntimeException e ) {
            throw new RegimentException( "gRPC JoinRegiment failed.", e );
        }
    }
}
