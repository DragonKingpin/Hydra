package com.walnut.odin.proc.client.transport.husky;

import com.pinecone.framework.util.id.GuidAllocator;
import com.pinecone.hydra.proc.ProcessManager;
import com.pinecone.hydra.proc.UProcess;
import com.pinecone.hydra.uma.DuplexAppointClient;
import com.pinecone.hydra.uma.wolf.WolvesAppointClient;
import com.pinecone.hydra.umc.msg.ChannelControlBlock;
import com.pinecone.hydra.umc.msg.event.ChannelEventHandler;
import com.pinecone.hydra.umc.wolf.client.UlfAsyncMessengerChannelControlBlock;
import com.pinecone.hydra.umc.wolf.client.UlfClient;
import com.pinecone.hydra.umct.husky.HuskyCTPConstants;
import com.walnut.odin.proc.RemoteProcessServiceRPCException;
import com.walnut.odin.proc.client.RemoteProcessClientStateSynchronizedHandler;
import com.walnut.odin.proc.client.RemoteProcessCommandHandler;
import com.walnut.odin.proc.client.SlaveProcessLifecycleIface;
import com.walnut.odin.proc.client.port.RemoteProcessEventPort;
import com.walnut.odin.proc.client.port.RemoteProcessMirrorPort;
import com.walnut.odin.proc.client.transport.RemoteProcessClientTransport;
import com.walnut.odin.proc.control.RemoteProcessControlFrameIface;
import com.walnut.odin.proc.entity.RemoteVitalizationResponse;
import com.walnut.odin.proc.server.transport.RemoteProcessControlTransportType;
import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.locks.ReentrantLock;

public final class HuskyRemoteProcessClientTransport implements RemoteProcessClientTransport, RemoteProcessMirrorPort {

    protected static final int ControlPassiveChannelLine = 2;

    protected final UlfClient                            mRPCClient;
    protected final long                                 mnClientId;
    protected final ReentrantLock                        mControlRecoveryLock = new ReentrantLock();
    protected volatile boolean                           mbControlSubsystemReady;
    protected volatile DuplexAppointClient               mDuplexAppointClient;
    protected SlaveProcessLifecycleIface                 mProcessLifecycleIface;
    protected RemoteProcessControlFrameIface             mControlFrameIface;
    protected RemoteProcessControlStateSynchronizer      mStateSynchronizer;
    protected ChannelEventHandler                        mControlChannelConnectedHandler;
    protected RemoteProcessCommandHandler                mCommands;
    protected RemoteProcessClientStateSynchronizedHandler mListener;
    protected ProcessManager                             mProcessManager;

    public HuskyRemoteProcessClientTransport( UlfClient rpcClient ) {
        this.mRPCClient = rpcClient;
        this.mnClientId = rpcClient.getMessageNodeId();
    }

    @Override
    public long getClientId() {
        return this.mnClientId;
    }

    @Override
    public RemoteProcessControlTransportType transportType() {
        return RemoteProcessControlTransportType.Husky;
    }

    @Override
    public boolean isReady() {
        return this.mbControlSubsystemReady;
    }

    @Override
    public void connect(
            RemoteProcessCommandHandler commands, ProcessManager manager, RemoteProcessClientStateSynchronizedHandler listener
    ) throws RemoteProcessServiceRPCException {
        this.mCommands       = commands;
        this.mListener       = listener;
        this.mProcessManager = manager;
        this.initRPCSubsystem();
        this.vitalizeRPCSubsystem();
    }

    @Override
    public RemoteProcessEventPort events() {
        return ( nId, report ) -> this.mProcessLifecycleIface.reportProcessTerminated( nId, report );
    }

    @Override
    public void reportProcessMirror( UProcess process ) {
        this.mStateSynchronizer.reportProcessMirror( process );
    }

    @Override
    public String confirmProcessCreated( RemoteVitalizationResponse response ) {
        return this.mProcessLifecycleIface.reportProcessCreated( this.mnClientId, response );
    }

    protected void notifyControlStateSynchronized( String szReason ) {
        this.mListener.afterControlStateSynchronized( szReason );
    }

    protected ProcessManager localProcessManager() {
        return this.mProcessManager;
    }

    protected GuidAllocator getGuidAllocator() {
        return this.mCommands.getGuidAllocator();
    }

    protected Logger getLogger() {
        return LoggerFactory.getLogger( this.getClass() );
    }

    public DuplexAppointClient duplexAppointClient() {
        return this.mDuplexAppointClient;
    }

    protected void initRPCSubsystem() throws RemoteProcessServiceRPCException {
        if ( this.mDuplexAppointClient != null && !this.mDuplexAppointClient.getMessageNode().isTerminated() ) {
            throw new IllegalStateException( "DuplexAppointClient has started." );
        }

        this.mDuplexAppointClient = new WolvesAppointClient( this.mRPCClient );
        try {
            this.mDuplexAppointClient.compile( SlaveProcessLifecycleIface.class, false );
            this.mDuplexAppointClient.compile( RemoteProcessControlFrameIface.class, false );
            this.mProcessLifecycleIface = this.mDuplexAppointClient.getIface( SlaveProcessLifecycleIface.class );
            this.mControlFrameIface     = this.mDuplexAppointClient.getIface( RemoteProcessControlFrameIface.class );
            this.mDuplexAppointClient.getRouteDispatcher().registerController( new ReactiveMasterProcessLifecycleController( this.mCommands ) );

            this.mStateSynchronizer        = new RemoteProcessControlStateSynchronizer( this, this.mControlFrameIface );
            this.registerControlChannelConnectedHandler();
        }
        catch ( Exception e ) {
            this.mProcessLifecycleIface = null;
            this.mControlFrameIface     = null;
            this.mStateSynchronizer     = null;
            throw new RemoteProcessServiceRPCException( e );
        }
    }

    protected void registerControlChannelConnectedHandler() {
        if ( this.mControlChannelConnectedHandler != null ) {
            return;
        }

        this.mControlChannelConnectedHandler = new ChannelEventHandler() {
            @Override
            public void afterEventTriggered( ChannelControlBlock block, Object context ) {
                if ( !HuskyRemoteProcessClientTransport.this.mbControlSubsystemReady ) {
                    HuskyRemoteProcessClientTransport.this.getLogger().info(
                            "[RemoteProcessControlSync] [ChannelConnected] (ClientId: `{}`) <SubsystemNotReady>",
                            HuskyRemoteProcessClientTransport.this.mnClientId
                    );
                    return;
                }

                if ( HuskyRemoteProcessClientTransport.this.isControlPassiveChannel( block ) ) {
                    HuskyRemoteProcessClientTransport.this.getLogger().info(
                            "[RemoteProcessControlSync] [ChannelConnected] (ClientId: `{}`) <PassiveChannelRequested>",
                            HuskyRemoteProcessClientTransport.this.mnClientId
                    );
                    HuskyRemoteProcessClientTransport.this.requestControlStateSynchronization( RemoteProcessControlSyncReasons.ChannelConnected );
                    return;
                }

                HuskyRemoteProcessClientTransport.this.getLogger().info(
                        "[RemoteProcessControlSync] [ChannelConnected] (ClientId: `{}`) <Requested>",
                        HuskyRemoteProcessClientTransport.this.mnClientId
                );
                HuskyRemoteProcessClientTransport.this.requestControlStateSynchronization( RemoteProcessControlSyncReasons.ChannelConnected );
            }
        };
        this.mRPCClient.registerChannelConnectedHandler( this.mControlChannelConnectedHandler );
    }

    protected boolean isControlPassiveChannel( ChannelControlBlock block ) {
        if ( !( block instanceof UlfAsyncMessengerChannelControlBlock ) ) {
            return false;
        }

        Channel channel = ( (UlfAsyncMessengerChannelControlBlock)block ).getChannel().getNativeHandle();
        Object passive = channel.attr( AttributeKey.valueOf( HuskyCTPConstants.HCTP_DUP_PASSIVE_CHANNEL_KEY ) ).get();
        return passive instanceof Boolean && (Boolean)passive;
    }

    protected void requestControlStateSynchronization( String szReason ) {
        if ( this.mStateSynchronizer == null ) {
            return;
        }
        this.mStateSynchronizer.requestSynchronize( szReason );
    }

    protected boolean synchronizeControlStateBlocking( String szReason ) {
        if ( this.mStateSynchronizer == null ) {
            return false;
        }
        return this.mStateSynchronizer.synchronizeBlocking( szReason );
    }

    protected void recoverControlPassiveChannels( String szReason, Throwable cause ) {
        if ( !( this.mDuplexAppointClient instanceof WolvesAppointClient ) ) {
            return;
        }
        if ( !this.mControlRecoveryLock.tryLock() ) {
            return;
        }

        try {
            this.getLogger().info(
                    "[RemoteProcessControlRecovery] Passive channel rebuild started. (Reason: `{}`) <Start>",
                    szReason
            );
            ( (WolvesAppointClient)this.mDuplexAppointClient ).rebuildPassiveChannels( ControlPassiveChannelLine );
            this.getLogger().info(
                    "[RemoteProcessControlRecovery] Passive channel rebuild done. (Reason: `{}`) <Done>",
                    szReason
            );
        }
        catch ( Exception e ) {
            if ( cause != null && cause != e ) {
                e.addSuppressed( cause );
            }
            this.getLogger().warn(
                    "[RemoteProcessControlRecovery] Passive channel rebuild failed. (Reason: `{}`) <Failure>",
                    szReason,
                    e
            );
        }
        finally {
            this.mControlRecoveryLock.unlock();
        }
    }

    protected void vitalizeRPCSubsystem() throws RemoteProcessServiceRPCException {
        try {
            if ( this.mDuplexAppointClient.getMessageNode().isTerminated() ) {
                this.mDuplexAppointClient.execute();
                this.mDuplexAppointClient.embraces( ControlPassiveChannelLine );
            }
            this.mbControlSubsystemReady = this.synchronizeControlStateBlocking( RemoteProcessControlSyncReasons.Startup );
            if ( !this.mbControlSubsystemReady ) {
                throw new RemoteProcessServiceRPCException( "Remote process control synchronization failed during startup." );
            }
        }
        catch ( Exception e ) {
            throw new RemoteProcessServiceRPCException( e );
        }
    }


    @Override
    public void disconnect() {
        this.mbControlSubsystemReady = false;
        if ( this.mStateSynchronizer != null ) {
            this.mStateSynchronizer.close();
        }
        DuplexAppointClient client = this.mDuplexAppointClient;
        this.mDuplexAppointClient = null;
        if ( client != null ) {
            try {
                client.terminate();
            }
            finally {
                client.close();
                if ( this.mControlChannelConnectedHandler != null && this.mRPCClient.isTerminated() ) {
                    this.mRPCClient.deregisterChannelConnectedHandler( this.mControlChannelConnectedHandler );
                    this.mControlChannelConnectedHandler = null;
                }
            }
        }
    }
}
