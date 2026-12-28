package com.walnut.odin.proc.client.transport.grpc;

import com.pinecone.hydra.grpc.client.GrpcAppointClient;
import com.pinecone.hydra.proc.ProcessManager;
import com.walnut.odin.proc.RemoteProcessServiceRPCException;
import com.walnut.odin.proc.client.RemoteProcessClientStateSynchronizedHandler;
import com.walnut.odin.proc.client.RemoteProcessCommandHandler;
import com.walnut.odin.proc.client.port.RemoteProcessEventPort;
import com.walnut.odin.proc.client.transport.RemoteProcessClientTransport;
import com.walnut.odin.proc.server.transport.RemoteProcessControlTransportType;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.RemoteProcessControlFrame;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.RemoteProcessControlFrameType;
import io.grpc.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class GrpcRemoteProcessClientTransport implements RemoteProcessClientTransport {

    private static final Logger log = LoggerFactory.getLogger( GrpcRemoteProcessClientTransport.class );

    private final GrpcRemoteProcessClientConfig  mConfig;
    private final GrpcAppointClient              mClient;
    private final GrpcRemoteProcessEventPort     mEvents = new GrpcRemoteProcessEventPort( this );
    private final CompletableFuture<Void>        mStartup = new CompletableFuture<>();
    private final ScheduledExecutorService       mClock = Executors.newSingleThreadScheduledExecutor();
    private final ThreadPoolExecutor             mWorker = new ThreadPoolExecutor(
            1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>( 256 )
    );

    private RemoteProcessClientStateSynchronizedHandler mListener;
    private GrpcRemoteProcessCommandHandler             mCommands;
    private volatile GrpcRemoteProcessClientSession     mSession;
    private long                                       mnRetryMillis;

    public GrpcRemoteProcessClientTransport( GrpcRemoteProcessClientConfig config ) {
        this.mConfig       = config;
        this.mClient       = new GrpcAppointClient( config.mnClientId, config );
        this.mnRetryMillis = config.mnReconnectDelayMillis;
    }

    @Override
    public long getClientId() {
        return this.mConfig.mnClientId;
    }

    @Override
    public RemoteProcessControlTransportType transportType() {
        return RemoteProcessControlTransportType.Grpc;
    }

    @Override
    public RemoteProcessEventPort events() {
        return this.mEvents;
    }

    @Override
    public boolean isReady() {
        GrpcRemoteProcessClientSession session = this.mSession;
        return session != null && session.isReady();
    }

    public Channel readyChannel() {
        if ( !this.isReady() ) {
            throw new IllegalStateException( "Control stream is not ready." );
        }
        return this.mClient.getChannel();
    }

    public long joinTimeoutMillis() {
        return this.mConfig.mnJoinTimeoutMillis;
    }

    @Override
    public void connect(
            RemoteProcessCommandHandler commands, ProcessManager manager, RemoteProcessClientStateSynchronizedHandler listener
    ) throws RemoteProcessServiceRPCException {
        synchronized ( this ) {
            if ( this.mCommands != null || this.mClock.isShutdown() || !this.mConfig.isEnable() ) {
                throw new RemoteProcessServiceRPCException( "Control transport already started, closed or disabled." );
            }
            this.mCommands = new GrpcRemoteProcessCommandHandler( commands );
            this.mListener = listener;
        }
        try {
            this.mClient.execute();
            this.open();
            this.mStartup.get( this.mConfig.mnHandshakeTimeoutMillis, TimeUnit.MILLISECONDS );
            long nInterval = this.mConfig.getHeartbeatIntervalMillis();
            this.mClock.scheduleWithFixedDelay( this::heartbeat, nInterval, nInterval, TimeUnit.MILLISECONDS );
        }
        catch ( Exception e ) {
            this.disconnect();
            if ( e instanceof InterruptedException ) {
                Thread.currentThread().interrupt();
            }
            throw new RemoteProcessServiceRPCException( "Failed to establish Odin control stream.", e );
        }
    }

    private synchronized void open() {
        if ( this.mClock.isShutdown() ) {
            return;
        }
        GrpcRemoteProcessClientSession session = new GrpcRemoteProcessClientSession( this );
        this.mSession = session;
        try {
            session.open( this.mClient.getChannel(), this.mClock.schedule( () -> {
                if ( !session.isReady() ) {
                    this.failed( session, new TimeoutException( "CLIENT_READY timeout" ) );
                }
            }, this.mConfig.mnHandshakeTimeoutMillis, TimeUnit.MILLISECONDS ) );
        }
        catch ( RuntimeException e ) {
            this.failed( session, e );
        }
    }

    synchronized void ready( GrpcRemoteProcessClientSession session ) {
        if ( this.mSession != session ) {
            return;
        }
        this.mnRetryMillis = this.mConfig.mnReconnectDelayMillis;
        if ( !this.mStartup.complete( null ) ) {
            this.mListener.afterControlStateSynchronized( "grpc-reconnected" );
        }
        this.requestFlush();
    }

    synchronized void failed( GrpcRemoteProcessClientSession session, Throwable cause ) {
        if ( this.mSession != session ) {
            return;
        }
        this.mSession = null;
        this.closeSession( session );
        log.warn( "Odin gRPC stream disconnected, clientId: {}, cause: {}", this.getClientId(), cause.toString() );
        if ( this.mConfig.isAutoReconnect() && !this.mClock.isShutdown() ) {
            this.mClock.schedule( this::open, this.mnRetryMillis, TimeUnit.MILLISECONDS );
            this.mnRetryMillis = Math.min( this.mnRetryMillis * 2, this.mConfig.mnMaxReconnectDelayMillis );
        }
        else {
            this.mStartup.completeExceptionally( cause );
        }
    }

    private void heartbeat() {
        GrpcRemoteProcessClientSession session = this.mSession;
        if ( session != null && session.isReady() ) {
            try {
                session.heartbeat();
            }
            catch ( RuntimeException e ) {
                this.failed( session, e );
            }
        }
    }

    void command( GrpcRemoteProcessClientSession session, RemoteProcessControlFrame request ) {
        this.enqueue( session, () -> {
            RemoteProcessControlFrame reply = this.mCommands.execute( request, session.frame( RemoteProcessControlFrameType.COMMAND_RESULT ) );
            session.send( reply );
        } );
    }

    void requestFlush() {
        GrpcRemoteProcessClientSession session = this.mSession;
        this.enqueue( session, () -> this.mEvents.flush( session ) );
    }

    // A fast process can terminate inside START. Serialize its report behind the command reply.
    private void enqueue( GrpcRemoteProcessClientSession session, Runnable action ) {
        if ( session == null || session != this.mSession || !session.isReady() ) {
            return;
        }
        try {
            this.mWorker.execute( () -> {
                if ( session == this.mSession && session.isReady() ) {
                    try {
                        action.run();
                    }
                    catch ( RuntimeException e ) {
                        this.failed( session, e );
                    }
                }
            } );
        }
        catch ( RejectedExecutionException e ) {
            this.failed( session, e );
        }
    }

    synchronized void closeByServer( GrpcRemoteProcessClientSession session ) {
        if ( session == this.mSession ) {
            this.disconnect();
        }
    }

    private void closeSession( GrpcRemoteProcessClientSession session ) {
        if ( session != null ) {
            try {
                session.close();
            }
            catch ( RuntimeException e ) {
                log.debug( "Control stream already closed.", e );
            }
        }
    }

    @Override
    public synchronized void disconnect() {
        GrpcRemoteProcessClientSession session = this.mSession;
        this.mSession = null;
        this.mStartup.completeExceptionally( new IllegalStateException( "Processor stopped." ) );
        this.mClock.shutdownNow();
        this.mWorker.shutdownNow();
        this.closeSession( session );
        this.mClient.close();
    }
}
