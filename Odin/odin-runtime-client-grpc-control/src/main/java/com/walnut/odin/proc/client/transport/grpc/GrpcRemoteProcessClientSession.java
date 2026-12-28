package com.walnut.odin.proc.client.transport.grpc;

import com.walnut.odin.proc.server.transport.grpc.lifecycle.ClientMuster;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.HeartbeatFrame;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.RemoteProcessControlFrame;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.RemoteProcessControlFrameType;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.RemoteProcessLifecycleGrpc;
import io.grpc.Channel;
import io.grpc.stub.StreamObserver;

import java.util.UUID;
import java.util.concurrent.ScheduledFuture;

final class GrpcRemoteProcessClientSession implements StreamObserver<RemoteProcessControlFrame> {

    private final GrpcRemoteProcessClientTransport mOwner;
    private StreamObserver<RemoteProcessControlFrame> mStream;
    private volatile String mszSessionGuid;
    private ScheduledFuture<?> mDeadline;

    GrpcRemoteProcessClientSession( GrpcRemoteProcessClientTransport owner ) {
        this.mOwner = owner;
    }

    synchronized void open( Channel channel, ScheduledFuture<?> deadline ) {
        this.mDeadline = deadline;
        this.mStream = RemoteProcessLifecycleGrpc.newStub( channel ).control( this );
        this.send( this.frame( RemoteProcessControlFrameType.CLIENT_MUSTER ).setClientMuster(
                ClientMuster.newBuilder().setClientId( this.mOwner.getClientId() ).setRuntime( "java" )
        ).build() );
    }

    RemoteProcessControlFrame.Builder frame( RemoteProcessControlFrameType type ) {
        return RemoteProcessControlFrame.newBuilder().setClientId( this.mOwner.getClientId() )
                .setFrameGuid( UUID.randomUUID().toString() ).setFrameType( type ).setCreateTimeMillis( System.currentTimeMillis() );
    }

    boolean isReady() {
        return this.mszSessionGuid != null;
    }

    void heartbeat() {
        this.send( this.frame( RemoteProcessControlFrameType.HEARTBEAT ).setHeartbeat(
                HeartbeatFrame.newBuilder().setTimestampMillis( System.currentTimeMillis() ).setStatus( "READY" )
        ).build() );
    }

    synchronized void send( RemoteProcessControlFrame frame ) {
        if ( this.mStream == null ) {
            throw new IllegalStateException( "Control stream closed." );
        }
        this.mStream.onNext( frame );
    }

    synchronized void close() {
        if ( this.mDeadline != null ) {
            this.mDeadline.cancel( false );
        }
        this.mszSessionGuid = null;
        if ( this.mStream != null ) {
            StreamObserver<RemoteProcessControlFrame> stream = this.mStream;
            this.mStream = null;
            stream.onCompleted();
        }
    }

    @Override
    public void onNext( RemoteProcessControlFrame frame ) {
        if ( frame.getClientId() != this.mOwner.getClientId() ) {
            this.onError( new IllegalStateException( "Unexpected control client ID." ) );
            return;
        }
        if ( frame.getFrameType() == RemoteProcessControlFrameType.CLIENT_READY ) {
            String szGuid = frame.getClientReady().getSessionGuid();
            if ( szGuid.isBlank() || frame.getClientReady().getClientId() != frame.getClientId() || this.isReady() ) {
                this.onError( new IllegalStateException( "Invalid or repeated CLIENT_READY." ) );
                return;
            }
            this.mDeadline.cancel( false );
            this.mszSessionGuid = szGuid;
            this.mOwner.ready( this );
        }
        else if ( !this.isReady() || frame.getFrameType() == RemoteProcessControlFrameType.ERROR ) {
            this.onError( new IllegalStateException( "Control rejected: " + frame.getError().getMessage() ) );
        }
        else if ( frame.getFrameType() == RemoteProcessControlFrameType.APOPTOSIS && !frame.hasProcessId() && !frame.hasProcessSignal() ) {
            this.mOwner.closeByServer( this );
        }
        else if ( frame.getFrameType() != RemoteProcessControlFrameType.HEARTBEAT ) {
            this.mOwner.command( this, frame );
        }
    }

    @Override
    public void onError( Throwable cause ) {
        this.mOwner.failed( this, cause );
    }

    @Override
    public void onCompleted() {
        this.onError( new IllegalStateException( "Server closed control stream." ) );
    }
}
