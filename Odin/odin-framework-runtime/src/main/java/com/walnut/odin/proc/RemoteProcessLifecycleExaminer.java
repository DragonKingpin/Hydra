package com.walnut.odin.proc;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.pinecone.hydra.proc.ProcessManager;
import com.pinecone.hydra.proc.UProcess;
import com.pinecone.hydra.proc.UProcessStatus;
import com.pinecone.hydra.proc.image.ExecutionImage;
import com.pinecone.hydra.proc.image.ImageModifier;
import com.walnut.odin.proc.client.RemoteProcessEventHandler;
import com.walnut.odin.proc.client.SlaveProcessLifecycleIface;
import com.walnut.odin.proc.client.port.RemoteProcessEventPort;

public class RemoteProcessLifecycleExaminer implements ProcessLifecycleExaminer {

    protected Logger                       mLogger;
    protected RemoteProcessManagerNode     mRemoteProcessManagerNode;
    protected RemoteProcessEventPort   mEventPort;
    protected ProcessManager               mProcessManager;
    protected ImageModifier                mImageModifier;

    public RemoteProcessLifecycleExaminer( RemoteProcessManagerNode remoteProcessManagerNode, SlaveProcessLifecycleIface slaveProcessLifecycleIface ) {
        this( remoteProcessManagerNode, slaveProcessLifecycleIface::reportProcessTerminated );
    }

    public RemoteProcessLifecycleExaminer( RemoteProcessManagerNode remoteProcessManagerNode, RemoteProcessEventPort eventPort ) {
        this.mEventPort                 = eventPort;
        this.mRemoteProcessManagerNode   = remoteProcessManagerNode;
        this.mProcessManager             = remoteProcessManagerNode.localProcessManager();
        this.mImageModifier              = this.mProcessManager.getImageModifier();
        this.mLogger                     = LoggerFactory.getLogger( this.getClass() );
    }

    @Override
    public ImageModifier imageModifier() {
        return this.mImageModifier;
    }

    @Override
    public void startProcess( UProcess process ) {
        synchronized ( process ) {
            UProcessStatus status = process.getStatus();
            if ( status != UProcessStatus.Created && status != UProcessStatus.Registered ) {
                throw new IllegalStateException( "Cannot start process " + process.getPID() + " in state " + status );
            }
            this.activate( process );
        }
    }

    protected void activate( UProcess process ) {
        this.mLogger.info( "[RemoteProcessVitalization] (Process: `{}`, PID: `{}`) <InstructionAccepted>", process.getName(), process.getPID() );
        this.mImageModifier.addSystemProcessEventHandler( process.getEntryPoint(), new RemoteProcessEventHandler(
                this.mRemoteProcessManagerNode, this.mEventPort
        ) );

        process.start(); // TODO, Process Joint

        this.mRemoteProcessManagerNode.notifyProcessLifecycleHandlers(
                process.getExecutionImage().getImageAddress(), process.getEntryPoint(), UProcessStatus.Activated
        );

        this.mLogger.info( "[RemoteProcessVitalization] (Process: `{}`, PID: `{}`) <InstructionPerformed>", process.getName(), process.getPID() );
    }

}
