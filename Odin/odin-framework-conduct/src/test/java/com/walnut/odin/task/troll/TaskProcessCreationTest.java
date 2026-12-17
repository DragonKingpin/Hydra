package com.walnut.odin.task.troll;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.Logger;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.proc.UProcess;
import com.pinecone.hydra.task.TaskInstanceStatus;
import com.pinecone.hydra.task.kom.instance.InstanceEntry;
import com.pinecone.hydra.task.kom.instance.InstanceInstrument;
import com.walnut.odin.conduct.entity.InstanceExec;
import com.walnut.odin.conduct.lifecycle.TaskInstanceLifecycleExaminer;
import com.walnut.odin.dispatch.AdaptiveCapacityDispatchStrategy;
import com.walnut.odin.dispatch.GenericI32TaskQueue;
import com.walnut.odin.dispatch.TaskDispatcher;
import com.walnut.odin.dispatch.TaskExecutionProcessor;
import com.walnut.odin.dispatch.TaskInstanceConsumer;
import com.walnut.odin.dispatch.TaskLaunchContext;
import com.walnut.odin.dispatch.TaskQueueMeta;
import com.walnut.odin.proc.entity.RemoteProcessCreationContext;
import com.walnut.odin.proc.server.RemoteProcessManagerServer;
import com.walnut.odin.task.RavenTaskInstance;
import com.walnut.odin.task.mapper.InstanceExecMapper;

class TaskProcessCreationTest {

    private final InstanceEntry mEntry = Mockito.mock( InstanceEntry.class );
    private final RavenTaskInstance mInstance = Mockito.mock( RavenTaskInstance.class );
    private final UProcess mProcess = Mockito.mock( UProcess.class );
    private final GUID mGuid = Mockito.mock( GUID.class );
    private final GUID mPid = Mockito.mock( GUID.class );
    private final LaunchFeature mFeature = new LaunchFeature();
    private final TrollTaskExecutionLauncher mLauncher = Mockito.mock( TrollTaskExecutionLauncher.class, Mockito.CALLS_REAL_METHODS );

    @BeforeEach
    void prepare() {
        this.mLauncher.mLogger = Mockito.mock( Logger.class );
        this.mLauncher.mInstanceInstrument = Mockito.mock( InstanceInstrument.class );
        this.mLauncher.mInstanceExecMapper = Mockito.mock( InstanceExecMapper.class );
        this.mLauncher.mTaskInstanceLifecycleExaminer = Mockito.mock( TaskInstanceLifecycleExaminer.class );
        this.mLauncher.mRemoteProcessManagerServer = Mockito.mock( RemoteProcessManagerServer.class );
        this.mFeature.setExecutedProcessor( "edge" );
        this.mFeature.withDesignatedImageURI( URI.create( "image:/test" ) );
        Mockito.when( this.mInstance.getInstanceEntry() ).thenReturn( this.mEntry );
        Mockito.when( this.mEntry.getGuid() ).thenReturn( this.mGuid );
        Mockito.when( this.mEntry.getSequenceCnt() ).thenReturn( 3 );
        Mockito.when( this.mEntry.getRetryCnt() ).thenReturn( 1 );
        Mockito.when( this.mProcess.getPID() ).thenReturn( this.mPid );
    }

    @Test
    void losingClaimNeverContactsProcessorOrFailsTheWinner() throws Exception {
        Assertions.assertNull( this.mLauncher.createPreparedRemotely( this.mInstance, 12L, this.mFeature ) );
        Mockito.verifyNoInteractions( this.mLauncher.mRemoteProcessManagerServer, this.mLauncher.mInstanceExecMapper );
        Mockito.verify( this.mLauncher.mTaskInstanceLifecycleExaminer ).claimProcessCreation( this.mEntry, false );
        Mockito.verifyNoMoreInteractions( this.mLauncher.mTaskInstanceLifecycleExaminer );
    }

    @Test
    void missingCreateReplyDoesNotMakeTheAttemptRetryable() throws Exception {
        Mockito.when( this.mLauncher.mTaskInstanceLifecycleExaminer.claimProcessCreation( this.mEntry, false ) ).thenReturn( true );
        Assertions.assertThrows( InstanceLaunchException.class,
                () -> this.mLauncher.createPreparedRemotely( this.mInstance, 12L, this.mFeature ) );
        Mockito.verify( this.mLauncher.mRemoteProcessManagerServer ).createRemoteUProcess(
                Mockito.eq( 12L ), Mockito.any( RemoteProcessCreationContext.class )
        );
        Mockito.verifyNoInteractions( this.mLauncher.mInstanceExecMapper );
        Mockito.verify( this.mLauncher.mTaskInstanceLifecycleExaminer ).claimProcessCreation( this.mEntry, false );
        Mockito.verifyNoMoreInteractions( this.mLauncher.mTaskInstanceLifecycleExaminer );
    }

    @Test
    void readBackAfterLostCommitReplyRequiresMatchingPidProcessorAndCurrentRetry() {
        InstanceExec exec = Mockito.mock( InstanceExec.class );
        Mockito.when( this.mLauncher.mTaskInstanceLifecycleExaminer.bindCreatedProcess( this.mEntry, this.mPid, "edge" ) )
                .thenThrow( new IllegalStateException( "lost response" ) );
        Mockito.when( this.mLauncher.mInstanceExecMapper.queryByInstanceGuidAndRetry( this.mGuid, 3, 1 ) ).thenReturn( exec );
        Mockito.when( exec.getProcessGuid() ).thenReturn( this.mPid );
        Mockito.when( exec.getExecutedProcessor() ).thenReturn( "edge" );
        Mockito.when( exec.getExecState() ).thenReturn( "Submitted" );
        Assertions.assertTrue( this.mLauncher.afterProcessCreated( this.mInstance, this.mProcess, this.mFeature ) );
        InstanceEntry current = Mockito.mock( InstanceEntry.class );
        Mockito.when( this.mLauncher.mInstanceInstrument.getInstanceEntry( this.mGuid ) ).thenReturn( current );
        Mockito.when( current.getInstanceStatus() ).thenReturn( TaskInstanceStatus.ProcessStandby );
        Mockito.when( current.getSequenceCnt() ).thenReturn( 3 );
        Mockito.when( current.getRetryCnt() ).thenReturn( 2, 1 );
        Assertions.assertFalse( this.mLauncher.canStart( this.mInstance, this.mProcess, this.mFeature ) );
        Assertions.assertTrue( this.mLauncher.canStart( this.mInstance, this.mProcess, this.mFeature ) );
        Assertions.assertFalse( this.mLauncher.canStart( this.mInstance, this.mProcess, this.mFeature ) );
        Mockito.verify( this.mProcess, Mockito.never() ).kill();
    }

    @Test
    void conflictingPidCannotStartOrOverwriteTheWinner() {
        InstanceExec exec = Mockito.mock( InstanceExec.class );
        Mockito.when( this.mLauncher.mInstanceExecMapper.queryByInstanceGuidAndRetry( this.mGuid, 3, 1 ) ).thenReturn( exec );
        Mockito.when( exec.getProcessGuid() ).thenReturn( Mockito.mock( GUID.class ) );
        Assertions.assertFalse( this.mLauncher.afterProcessCreated( this.mInstance, this.mProcess, this.mFeature ) );
        Mockito.verify( this.mProcess ).kill();
        Mockito.verify( this.mLauncher.mInstanceExecMapper ).queryByInstanceGuidAndRetry( this.mGuid, 3, 1 );
        Mockito.verifyNoMoreInteractions( this.mLauncher.mInstanceExecMapper );
    }

    @Test
    void skippedClaimConsumesNoCapacityAndFullDesignatedProcessorWaits() throws Exception {
        TaskQueueMeta meta = Mockito.mock( TaskQueueMeta.class );
        Mockito.when( meta.getMaxCapacity() ).thenReturn( 1 );
        GenericI32TaskQueue queue = new GenericI32TaskQueue( meta );
        TaskInstanceConsumer consumer = Mockito.mock( TaskInstanceConsumer.class );
        TaskLaunchContext context = TaskLaunchContext.of( this.mInstance, this.mFeature.withProcessorDesignated( "edge" ) );
        Assertions.assertTrue( queue.pipeConsume( List.of( context ), consumer ).isEmpty() );
        Assertions.assertEquals( 1, queue.pendingCapacity() );
        Mockito.when( consumer.tryConsume( context ) ).thenReturn( true );
        queue.pipeConsume( List.of( context ), consumer );
        TaskExecutionProcessor processor = Mockito.mock( TaskExecutionProcessor.class );
        Mockito.when( processor.getName() ).thenReturn( "edge" );
        Mockito.when( processor.getTaskExecutionQueue() ).thenReturn( queue );
        Assertions.assertTrue( new AdaptiveCapacityDispatchStrategy().dispatch(
                List.of( processor ), List.of( context ), Mockito.mock( TaskDispatcher.class )
        ).isEmpty() );
    }
}
