package com.auto_proc;

import com.pinecone.Pinecone;
import com.pinecone.framework.system.CascadeSystem;
import com.pinecone.framework.util.json.JSONMaptron;
import com.pinecone.hydra.grpc.server.GrpcAppointServer;
import com.pinecone.hydra.grpc.server.GrpcServerConfig;
import com.pinecone.hydra.proc.ProcessManager;
import com.pinecone.hydra.proc.signal.ProcSignal;
import com.walnut.odin.proc.RemoteTerminationStatus;
import com.walnut.odin.proc.entity.RemoteProcessSignalResult;
import com.pinecone.hydra.proc.UProcessStatus;
import com.pinecone.hydra.proc.image.ArchEntryPointRunnable;
import com.pinecone.hydra.proc.image.LocalHostedClassImage;
import com.pinecone.hydra.umc.wolf.client.WolfMCClient;
import com.pinecone.hydra.umc.wolf.server.WolfMCServer;
import com.pinecone.hydra.umct.AddressMapping;
import com.pinecone.hydra.umct.stereotype.Controller;
import com.walnut.archcraft.ender.EnderHydra;
import com.walnut.odin.conduct.ProcessorLifecycleIface;
import com.walnut.odin.conduct.RavenCollectiveTaskLegionary;
import com.walnut.odin.conduct.entity.RegimentJoinRequest;
import com.walnut.odin.conduct.entity.RegimentJoinResponse;
import com.walnut.odin.conduct.transport.grpc.GrpcProcessorLifecyclePort;
import com.walnut.odin.proc.RemoteImageResolutionMode;
import com.walnut.odin.proc.RemoteProcess;
import com.walnut.odin.proc.RemoteProcessServiceRPCException;
import com.walnut.odin.proc.client.transport.grpc.GrpcRemoteProcessClientConfig;
import com.walnut.odin.proc.client.transport.grpc.GrpcRemoteProcessClientTransport;
import com.walnut.odin.proc.entity.RemoteProcessCreationContext;
import com.walnut.odin.proc.entity.RemoteTerminationReport;
import com.walnut.odin.proc.server.RavenRemoteProcessManagerServer;
import com.walnut.odin.proc.server.transport.RemoteProcessControlTransport;
import com.walnut.odin.proc.server.transport.grpc.GrpcRemoteProcessControlTransport;
import com.walnut.odin.proc.server.transport.husky.HuskyRemoteProcessControlTransportFactory;

import java.net.ServerSocket;
import java.net.URI;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Isolated transport integration test. Real Raven server, two independent Java hosts, no task scheduler or database. */
public class ProcessorTransportSmoke extends EnderHydra {

    private final Map<Long, AtomicInteger> mStarts = new ConcurrentHashMap<>();
    private final CountDownLatch mRelease = new CountDownLatch( 1 );
    private final CountDownLatch mWaiting = new CountDownLatch( 1 );
    private final CountDownLatch mInterrupted = new CountDownLatch( 1 );
    private final CountDownLatch mAllowExit = new CountDownLatch( 1 );

    public ProcessorTransportSmoke( String[] args, CascadeSystem parent ) {
        super( args, "ProcessorTransportSmoke", parent );
    }

    @Controller
    @AddressMapping( "com.walnut.odin.conduct.ProcessorLifecycleIface." )
    public static class RegistrationProbe implements ProcessorLifecycleIface {

        final Map<Long, AtomicInteger> mJoins = new ConcurrentHashMap<>();

        @Override
        @AddressMapping( "joinRegiment" )
        public RegimentJoinResponse joinRegiment( RegimentJoinRequest request ) {
            require( request.getNodeName().equals( request.getMetadata().get( "owner" ) ), "Registration metadata missing" );
            this.mJoins.computeIfAbsent( request.getClientId(), id -> new AtomicInteger() ).incrementAndGet();
            RegimentJoinResponse response = new RegimentJoinResponse();
            response.setName( request.getNodeName() );
            response.setControlClientId( request.getClientId() );
            response.setQueueMaxCapacity( 3 );
            return response;
        }
    }

    static class GrpcProbe extends GrpcRemoteProcessControlTransport {

        GrpcProbe( RavenRemoteProcessManagerServer server, GrpcAppointServer endpoint ) {
            super( server, endpoint, null );
        }

        void interruptSession( long nClientId ) {
            this.resolveActiveSession( nClientId ).closeByServer( "test disconnect" );
        }
    }

    static void require( boolean bOk, String szReason ) {
        if ( !bOk ) {
            throw new AssertionError( szReason );
        }
    }

    private void install( RavenCollectiveTaskLegionary legionary ) throws Exception {
        ProcessManager manager = legionary.processManager();
        AtomicInteger starts = new AtomicInteger();
        this.mStarts.put( legionary.getClientId(), starts );
        manager.getImageLoader().registerLocalScopeExecutionImage( "odin/probe/" + legionary.getClientId(), new LocalHostedClassImage(
                "execute", () -> new ArchEntryPointRunnable() {
                    @Override
                    public int main( Map<String, String> args ) throws Exception {
                        starts.incrementAndGet();
                        if ( !"a=b".equals( args.get( "value" ) ) ) {
                            throw new IllegalStateException( "Argument truncated" );
                        }
                        if ( !"test".equals( this.ownedProcess().getEnvironmentVariables().get( "PROBE" ) ) ) {
                            throw new IllegalStateException( "Missing environment" );
                        }
                        if ( "signal".equals( args.get( "mode" ) ) ) {
                            ProcessorTransportSmoke.this.mWaiting.countDown();
                            try {
                                ProcessorTransportSmoke.this.mAllowExit.await( 50, TimeUnit.SECONDS );
                                throw new IllegalStateException( "Expected interrupt" );
                            }
                            catch ( InterruptedException expected ) {
                                ProcessorTransportSmoke.this.mInterrupted.countDown();
                                ProcessorTransportSmoke.this.mAllowExit.await( 10, TimeUnit.SECONDS );
                            }
                        }
                        if ( "wait".equals( args.get( "mode" ) ) ) {
                            require( ProcessorTransportSmoke.this.mRelease.await( 15, TimeUnit.SECONDS ), "Start waited for completion" );
                        }
                        if ( "fail".equals( args.get( "mode" ) ) ) {
                            throw new IllegalArgumentException( "intentional transport failure" );
                        }
                        return 7;
                    }
                }, manager
        ) );
        legionary.setProcessorRegisterMetadata( Map.of( "owner", legionary.getName() ) );
        legionary.startService();
        require( legionary.joinRegiment().getQueueMaxCapacity() == 3, "Registration response lost" );
    }

    private void execute( RavenRemoteProcessManagerServer server, long nClientId, String szMode ) throws Exception {
        RemoteProcessControlTransport driver = server.transportRegistry().requireTransport( nClientId );
        AtomicInteger starts = this.mStarts.get( nClientId );
        int nBefore = starts.get();
        RemoteProcessCreationContext context = RemoteProcessCreationContext.of(
                new URI( "uofs:///sys/public/global/exe/images/odin/probe/" + nClientId + "/execute" ), this.getPID(),
                Map.of( "value", "a=b", "mode", szMode ), Map.of( "PROBE", "test" )
        ).withImageResolutionMode( RemoteImageResolutionMode.REMOTE_CLIENT_IMAGE );
        RemoteProcess process = server.createRemoteUProcess( nClientId, context ).getProcess();
        require( process != null && starts.get() == nBefore, "Create must not start execution" );
        require( driver.hasOwnProcess( nClientId, process.getPID() ), "Missing PID ownership" );
        require( driver.containProcess( nClientId, process.getPID() ), "Missing local process" );
        CompletableFuture<RemoteTerminationReport> completion = new CompletableFuture<>();
        process.addRemoteEventHandler( ( id, status, cause ) -> {
            if ( id == nClientId && status.isTerminal() && cause instanceof RemoteTerminationReport ) {
                completion.complete( (RemoteTerminationReport) cause );
            }
        } );
        server.startRemoteUProcess( process.getPID() );
        if ( "wait".equals( szMode ) ) {
            require( process.getPID().toString().equals( process.retrieveRemoteRuntimeMeta().getPID() ), "Wrong runtime PID" );
            try {
                server.startRemoteUProcess( process.getPID() );
                throw new AssertionError( "Second start was accepted" );
            }
            catch ( RemoteProcessServiceRPCException expected ) {
                require( expected.toString().contains( "Cannot start process" ), "Unexpected rejection: " + expected );
            }
            finally {
                this.mRelease.countDown();
            }
        }
        if ( "signal".equals( szMode ) ) {
            require( this.mWaiting.await( 5, TimeUnit.SECONDS ), "Process did not start" );
            long nDuration = Long.getLong( "odin.test.holdMillis", 0L );
            if ( nDuration > 0 ) {
                require( !this.mInterrupted.await( nDuration, TimeUnit.MILLISECONDS ), "Premature interrupt" );
            }
            RemoteProcessSignalResult result = server.signalRemoteUProcess( process.getPID(), ProcSignal.SIGINT, 2000L, "test" );
            require( result.isAccepted() && !result.isPhysicalClosed(), "Signal acceptance incorrectly reported" );
            require( this.mInterrupted.await( 5, TimeUnit.SECONDS ) && !completion.isDone(), "Signal did not reach the process" );
            this.mAllowExit.countDown();
        }
        RemoteTerminationReport report = completion.get( 15, TimeUnit.SECONDS );
        require( starts.get() == nBefore + 1, "Unexpected activation count: " + this.mStarts );
        require( report.getPID().equals( process.getPID().toString() ), "Wrong terminal PID: " + report.getPID() );
        if ( "signal".equals( szMode ) ) {
            require( report.optStatus() == RemoteTerminationStatus.SignalInterrupted, "Lost SIGINT termination" );
        }
        else if ( "fail".equals( szMode ) ) {
            require( process.getStatus() == UProcessStatus.Error && report.getErrorMsg().contains( "intentional" ), "Lost failure" );
        }
        else {
            require( report.getExitCode() == 7 && process.getStatus() == UProcessStatus.Terminated, "Lost exit code" );
        }
        System.out.println( "PASS " + driver.transportType() + " " + szMode + " PID=" + report.getPID() );
    }

    @Override
    public void vitalize() throws Exception {
        int nHuskyPort = Integer.getInteger( "odin.test.husky.port", 28775 );
        int nGrpcPort;
        try ( ServerSocket grpc = new ServerSocket( 0 ) ) {
            nGrpcPort = grpc.getLocalPort();
        }
        String szHusky = "{host:\"127.0.0.1\",port:" + nHuskyPort + ",SocketTimeout:3000,KeepAliveTimeout:3600,";
        WolfMCServer endpoint = new WolfMCServer( "", this, new JSONMaptron( szHusky + "MaximumConnections:100}" ) );
        RavenRemoteProcessManagerServer server = new RavenRemoteProcessManagerServer( this.processManager() );
        server.hookTransport( HuskyRemoteProcessControlTransportFactory.create( server, endpoint ) );
        GrpcServerConfig config = new GrpcServerConfig( Map.of( "port", nGrpcPort ), null );
        GrpcProbe grpc = new GrpcProbe( server, new GrpcAppointServer( config, this ) );
        server.hookTransport( grpc );
        RegistrationProbe probe = new RegistrationProbe();
        server.registerController( probe );
        server.compileIface( ProcessorLifecycleIface.class, false );
        server.startService();
        long nHusky = this.getSystemGuidAllocator72().nextGUIDi64();
        long nGrpc = this.getSystemGuidAllocator72().nextGUIDi64();
        WolfMCClient wolf = new WolfMCClient( nHusky, "", this, new JSONMaptron( szHusky + "ParallelChannels:3,AutoReconnect:true}" ) );
        RavenCollectiveTaskLegionary legacy = new RavenCollectiveTaskLegionary( "husky-test", this, wolf );
        GrpcRemoteProcessClientTransport driver = new GrpcRemoteProcessClientTransport(
                new GrpcRemoteProcessClientConfig( nGrpc, Map.of( "host", "127.0.0.1", "port", nGrpcPort, "heartbeatIntervalMillis", 250 ) )
        );
        RavenCollectiveTaskLegionary client = new RavenCollectiveTaskLegionary( "grpc-test", this, driver, new GrpcProcessorLifecyclePort( driver ) );
        try {
            this.install( legacy );
            this.install( client );
            this.execute( server, nHusky, "fast" );
            this.execute( server, nGrpc, "wait" );
            this.execute( server, nGrpc, "fail" );
            this.execute( server, nGrpc, "signal" );
            grpc.interruptSession( nGrpc );
            CodexHuskyReconnectDiceRig.await( "gRPC rejoin", 15000L, () -> probe.mJoins.get( nGrpc ).get() == 2 );
            this.execute( server, nGrpc, "fast" );
            this.execute( server, nHusky, "fast" );
            require( probe.mJoins.get( nHusky ).get() == 1 && probe.mJoins.get( nGrpc ).get() == 2, "Unexpected re-registration" );
            System.out.println( "PASS concurrent transports and isolated gRPC rejoin" );
        }
        finally {
            client.remoteProcessManagerClient().terminateService();
            legacy.remoteProcessManagerClient().terminateService();
            server.terminateService();
        }
    }

    public static void main( String[] args ) throws Exception {
        Path root = Path.of( "" ).toAbsolutePath();
        String[] launch = { "--workingPath=" + root, "--config=" + root.resolve( "system/setup/config.json5" ) };
        int nCode = Pinecone.init( ( Object... cfg ) -> {
            ProcessorTransportSmoke test = new ProcessorTransportSmoke( launch, Pinecone.sys() );
            Pinecone.sys().getTaskManager().add( test );
            test.vitalize();
            return 0;
        }, (Object[]) launch );
        System.exit( nCode );
    }
}
