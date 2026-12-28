package com.walnut.odin.proc.client.transport.grpc;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.proc.signal.ProcSignal;
import com.walnut.odin.proc.RemoteVitalizationStatus;
import com.walnut.odin.proc.client.RemoteProcessCommandHandler;
import com.walnut.odin.proc.entity.RemoteProcessSignalResult;
import com.walnut.odin.proc.entity.RemoteVitalizationResponse;
import com.walnut.odin.proc.entity.UProcessRuntimeMeta;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.CommandResult;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.ErrorFrame;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.ProcessRuntimeMeta;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.ProcessSignal;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.RemoteProcessControlFrame;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.RemoteProcessControlFrameType;

import java.util.Objects;

final class GrpcRemoteProcessCommandHandler {

    private final RemoteProcessCommandHandler mCommands;

    GrpcRemoteProcessCommandHandler( RemoteProcessCommandHandler commands ) {
        this.mCommands = commands;
    }

    RemoteProcessControlFrame execute( RemoteProcessControlFrame request, RemoteProcessControlFrame.Builder reply ) {
        String szCorrelation = request.getCorrelationGuid();
        if ( szCorrelation.isEmpty() ) {
            szCorrelation = request.getFrameGuid();
        }
        reply.setCorrelationGuid( szCorrelation );
        try {
            switch ( request.getFrameType() ) {
                case CREATE_REMOTE_PROCESS:
                case VITALIZE_REMOTE_PROCESS: {
                    return this.create( request, reply );
                }
                case START_REMOTE_PROCESS: {
                    this.mCommands.startLocalUProcess( this.processId( request ) );
                    return this.result( reply, true );
                }
                case QUERY_PROCESS_RUNTIME_META: {
                    UProcessRuntimeMeta meta = this.mCommands.queryProcessRuntimeMeta( this.processId( request ) );
                    if ( meta == null ) {
                        throw new IllegalArgumentException( "No such process." );
                    }
                    return reply.setFrameType( RemoteProcessControlFrameType.PROCESS_RUNTIME_META )
                            .setProcessRuntimeMeta( GrpcRemoteProcessFrameMapper.runtime( meta ) ).build();
                }
                case HAS_OWN_PROCESS: {
                    return this.result( reply, this.mCommands.hasOwnProcess( this.processId( request ) ) );
                }
                case CONTAIN_PROCESS: {
                    return this.result( reply, this.mCommands.containProcess( this.processId( request ) ) );
                }
                case APOPTOSIS:
                case SIGNAL_REMOTE_PROCESS: {
                    ProcessSignal signal = request.getProcessSignal();
                    String szPid = signal.getPid();
                    if ( szPid.isBlank() ) {
                        szPid = request.getProcessId().getPid();
                    }
                    if ( szPid.isBlank() || signal.getGraceTimeoutMillis() < 0 ) {
                        throw new IllegalArgumentException( "Invalid signal target or grace period." );
                    }
                    GUID pid = this.mCommands.getGuidAllocator().parse( szPid );
                    ProcSignal action = ProcSignal.SIGTERM;
                    if ( !signal.getSignal().isBlank() ) {
                        action = ProcSignal.parse( signal.getSignal() );
                    }
                    RemoteProcessSignalResult result = this.mCommands.signalLocalUProcess(
                            pid, action, signal.getGraceTimeoutMillis(), signal.getReason()
                    );
                    CommandResult.Builder receipt = CommandResult.newBuilder().setSuccess( result.isAccepted() )
                            .setMessage( Objects.toString( result.getMessage(), "" ) );
                    if ( result.isAccepted() && !result.isPhysicalClosed() ) {
                        UProcessRuntimeMeta meta = this.mCommands.queryProcessRuntimeMeta( pid );
                        if ( meta != null ) {
                            receipt.setProcessRuntimeMeta( GrpcRemoteProcessFrameMapper.runtime( meta ) );
                        }
                    }
                    return reply.setFrameType( RemoteProcessControlFrameType.COMMAND_RESULT ).setCommandResult( receipt ).build();
                }
                default: {
                    throw new IllegalArgumentException( "Unsupported command: " + request.getFrameType() );
                }
            }
        }
        catch ( Exception e ) {
            return reply.setFrameType( RemoteProcessControlFrameType.ERROR ).setError(
                    ErrorFrame.newBuilder().setErrorCode( "COMMAND_FAILED" ).setMessage( Objects.toString( e.getMessage(), e.getClass().getName() ) )
            ).build();
        }
    }

    private GUID processId( RemoteProcessControlFrame request ) {
        return this.mCommands.getGuidAllocator().parse( request.getProcessId().getPid() );
    }

    private RemoteProcessControlFrame result( RemoteProcessControlFrame.Builder reply, boolean bSuccess ) {
        return reply.setFrameType( RemoteProcessControlFrameType.COMMAND_RESULT )
                .setCommandResult( CommandResult.newBuilder().setSuccess( bSuccess ) ).build();
    }

    private RemoteProcessControlFrame create(
            RemoteProcessControlFrame request, RemoteProcessControlFrame.Builder reply
    ) throws Exception {
        RemoteVitalizationResponse response = this.mCommands.createLocalUProcess(
                GrpcRemoteProcessFrameMapper.mirror( request.getUprocessMirror() ), null
        );
        CommandResult.Builder result = CommandResult.newBuilder();
        if ( response.getStatus() == RemoteVitalizationStatus.New.getCode() ) {
            String szPid = response.getPID();
            if ( request.getFrameType() == RemoteProcessControlFrameType.VITALIZE_REMOTE_PROCESS ) {
                this.mCommands.startLocalUProcess( this.mCommands.getGuidAllocator().parse( szPid ) );
            }
            result.setSuccess( true ).setProcessRuntimeMeta( ProcessRuntimeMeta.newBuilder().setPid( szPid ) );
        }
        else {
            result.setMessage( Objects.toString( response.getErrorMsg(), "Process creation failed." ) );
        }
        return reply.setFrameType( RemoteProcessControlFrameType.COMMAND_RESULT ).setCommandResult( result ).build();
    }
}
