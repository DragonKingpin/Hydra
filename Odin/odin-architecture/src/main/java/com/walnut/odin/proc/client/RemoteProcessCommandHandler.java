package com.walnut.odin.proc.client;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.framework.util.id.GuidAllocator;
import com.pinecone.hydra.proc.UProcess;
import com.pinecone.hydra.proc.signal.ProcSignal;
import com.pinecone.hydra.system.component.Slf4jTraceable;
import com.walnut.odin.proc.RemoteProcessLifecycleException;
import com.walnut.odin.proc.entity.RemoteProcessSignalResult;
import com.walnut.odin.proc.entity.RemoteVitalizationResponse;
import com.walnut.odin.proc.entity.UProcessMirrorDTO;
import com.walnut.odin.proc.entity.UProcessRuntimeMeta;

/** Commands accepted from a control session. The runtime owns all local process state. */
public interface RemoteProcessCommandHandler extends Slf4jTraceable {

    GuidAllocator getGuidAllocator();

    RemoteVitalizationResponse createLocalUProcess( UProcessMirrorDTO mirror, UProcess[] process ) throws RemoteProcessLifecycleException;

    RemoteVitalizationResponse vitalizeLocalUProcess( UProcessMirrorDTO mirror ) throws RemoteProcessLifecycleException;

    void startLocalUProcess( GUID pid );

    boolean hasOwnProcess( GUID pid );

    boolean containProcess( GUID pid );

    UProcessRuntimeMeta queryProcessRuntimeMeta( GUID pid ) throws RemoteProcessLifecycleException;

    RemoteProcessSignalResult signalLocalUProcess( GUID pid, ProcSignal signal, long nGraceTimeoutMillis, String szReason );
}
