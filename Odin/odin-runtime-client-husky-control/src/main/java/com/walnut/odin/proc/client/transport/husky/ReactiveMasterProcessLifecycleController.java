package com.walnut.odin.proc.client.transport.husky;

import com.walnut.odin.proc.client.RemoteProcessCommandHandler;
import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GuidAllocator;
import com.pinecone.hydra.umct.AddressMapping;
import com.pinecone.hydra.umct.stereotype.Controller;
import com.walnut.odin.proc.RemoteProcessLifecycleException;
import com.pinecone.hydra.proc.signal.ProcSignal;
import com.walnut.odin.proc.RemoteVitalizationStatus;
import com.walnut.odin.proc.entity.RemoteProcessSignalResult;
import com.walnut.odin.proc.entity.RemoteVitalizationResponse;
import com.walnut.odin.proc.entity.UProcessMirrorDTO;
import com.walnut.odin.proc.entity.UProcessRuntimeMeta;

@Controller
@AddressMapping( "com.walnut.odin.proc.server.MasterProcessLifecycleIface." )
public class ReactiveMasterProcessLifecycleController implements Pinenut {

    private final RemoteProcessCommandHandler mRemoteProcessCommandHandler;

    private final GuidAllocator mGuidAllocator;

    public ReactiveMasterProcessLifecycleController( RemoteProcessCommandHandler remoteProcessManagerClient ) {
        this.mRemoteProcessCommandHandler = remoteProcessManagerClient;
        this.mGuidAllocator = remoteProcessManagerClient.getGuidAllocator();
    }

    @AddressMapping("startRemoteUProcess")
    public void startRemoteUProcess( String szPid ) {
        this.mRemoteProcessCommandHandler.startLocalUProcess( this.mGuidAllocator.parse(szPid) );
    }

    @AddressMapping("signalRemoteUProcess")
    public RemoteProcessSignalResult signalRemoteUProcess( String processId, String signal, long graceTimeoutMillis, String reason ) {
        return this.mRemoteProcessCommandHandler.signalLocalUProcess(
                this.mGuidAllocator.parse( processId ),
                ProcSignal.parse( signal ),
                graceTimeoutMillis,
                reason
        );
    }

    @AddressMapping("vitalizeRemoteUProcess")
    public RemoteVitalizationResponse vitalizeRemoteUProcess( UProcessMirrorDTO handlerDTO ) throws RemoteProcessLifecycleException {
        String imageAddress = handlerDTO == null ? null : handlerDTO.getImageAddress();
        this.mRemoteProcessCommandHandler.getLogger().info( "[RemoteProcessVitalization] [PRC] (Process: `{}`) <InstructionAccepted>", imageAddress );
        try {
            RemoteVitalizationResponse response = this.mRemoteProcessCommandHandler.vitalizeLocalUProcess( handlerDTO );
            this.mRemoteProcessCommandHandler.getLogger().info( "[RemoteProcessVitalization] [PRC] (Process: `{}`) <InstructionPerformed>", imageAddress );
            return response;
        }
        catch ( Throwable cause ) {
            this.mRemoteProcessCommandHandler.getLogger().warn(
                    "[RemoteProcessVitalization] [PRC] (Process: `{}`) <Failure>",
                    imageAddress,
                    cause
            );
            return this.errorResponse( handlerDTO, cause );
        }
    }

    @AddressMapping("createRemoteUProcess")
    public RemoteVitalizationResponse createRemoteUProcess( UProcessMirrorDTO handlerDTO ) throws RemoteProcessLifecycleException {
        String imageAddress = handlerDTO == null ? null : handlerDTO.getImageAddress();
        this.mRemoteProcessCommandHandler.getLogger().info( "[RemoteProcessCreation] [PRC] (Process: `{}`) <InstructionAccepted>", imageAddress );
        try {
            RemoteVitalizationResponse response = this.mRemoteProcessCommandHandler.createLocalUProcess( handlerDTO, null );
            this.mRemoteProcessCommandHandler.getLogger().info( "[RemoteProcessCreation] [PRC] (Process: `{}`) <InstructionPerformed>", imageAddress );
            return response;
        }
        catch ( Throwable cause ) {
            this.mRemoteProcessCommandHandler.getLogger().warn(
                    "[RemoteProcessCreation] [PRC] (Process: `{}`) <Failure>",
                    imageAddress,
                    cause
            );
            return this.errorResponse( handlerDTO, cause );
        }
    }

    private RemoteVitalizationResponse errorResponse( UProcessMirrorDTO handlerDTO, Throwable cause ) {
        RemoteVitalizationResponse response = new RemoteVitalizationResponse();
        response.setRemoteVitalizationStatus( RemoteVitalizationStatus.Error );
        response.setErrorMsg( this.describeThrowable( cause ) );
        if ( handlerDTO != null ) {
            response.setImageAddress( handlerDTO.getImageAddress() );
            response.setImageAddressURI( handlerDTO.isImageAddressURI() );
            try {
                response.setImageResolutionMode( handlerDTO.getImageResolutionMode() );
            }
            catch ( Exception ignored ) {
                // Preserve the original failure as the RPC response reason.
            }
        }
        return response;
    }

    private String describeThrowable( Throwable cause ) {
        if ( cause == null ) {
            return null;
        }
        String message = cause.getMessage();
        if ( message == null || message.trim().isEmpty() ) {
            return cause.getClass().getName();
        }
        return cause.getClass().getName() + ": " + message;
    }

    @AddressMapping("hasOwnProcess")
    public boolean hasOwnProcess( String processId ) {
        boolean has = this.mRemoteProcessCommandHandler.hasOwnProcess( this.mGuidAllocator.parse(processId) );
        return has;
    }

    @AddressMapping("containProcess")
    public boolean containProcess( String processId ) {
        boolean has = this.mRemoteProcessCommandHandler.containProcess( this.mGuidAllocator.parse(processId) );
        return has;
    }

    @AddressMapping("queryRemoteProcessRuntimeMeta")
    public UProcessRuntimeMeta queryRemoteProcessRuntimeMeta( String processId ) throws RemoteProcessLifecycleException {
        return this.mRemoteProcessCommandHandler.queryProcessRuntimeMeta( this.mGuidAllocator.parse(processId) );
    }

}
