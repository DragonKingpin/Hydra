package com.walnut.odin.conduct.schedule;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.pinecone.hydra.system.ko.MetaPersistenceException;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.task.TaskInstanceStatus;
import com.pinecone.hydra.task.kom.instance.InstanceEntry;
import com.walnut.odin.conduct.lifecycle.TaskInstanceTransitionReason;
import com.walnut.odin.conduct.lifecycle.TaskInstanceTransitionResult;
import com.walnut.odin.conduct.schedule.entity.InstanceDepartureResult;
import com.walnut.odin.dispatch.PipelineLaunchReport;
import com.walnut.odin.dispatch.TaskDispatchException;
import com.walnut.odin.dispatch.TaskLaunchContext;
import com.walnut.odin.task.launch.LaunchProvideTaskParam;
import com.walnut.odin.conduct.schedule.launch.RavenTaskLaunchParamResolver;
import com.walnut.odin.task.troll.GenericRavenTaskInstance;
import com.walnut.odin.task.troll.InstanceLaunchException;
import com.walnut.odin.task.troll.LaunchFeature;

public class RavenInstanceInstantaneousImpetus implements InstanceInstantaneousImpetus {

    protected Logger log = LoggerFactory.getLogger( this.getClass() );

    protected UniformTaskScheduler mTaskScheduler;
    protected InstanceDepartureGate mInstanceDepartureGate;

    public RavenInstanceInstantaneousImpetus( UniformTaskScheduler taskScheduler ) {
        this.mTaskScheduler = taskScheduler;
        this.mInstanceDepartureGate = taskScheduler.instanceDepartureGate();
    }

    @Override
    public UniformTaskScheduler taskScheduler() {
        return this.mTaskScheduler;
    }

    @Override
    public InstanceDepartureResult impel(
            Collection<InstanceEntry> instances, LocalDateTime scheduleTime, LaunchFeature launchFeature
    ) throws InstanceLaunchException, TaskDispatchException {
        try {
            InstanceDepartureResult result = this.mInstanceDepartureGate.prepareDeparture( instances, scheduleTime );
            for ( TaskLaunchContext context : result.getLaunchContexts() ) {
                context.getLaunchFeature().mergeLaunchOptions( launchFeature );
            }
            if ( !result.getLaunchContexts().isEmpty() ) {
                this.pipeLaunchPreparedOrWait( result.getLaunchContexts() );
            }
            else if ( launchFeature != null && launchFeature.isAllowInstantaneousDepartureBypass() ) {
                Collection<TaskLaunchContext> bypassed = this.prepareBypassedLaunchContexts( instances, scheduleTime, launchFeature );
                if ( !bypassed.isEmpty() ) {
                    this.pipeLaunchPreparedOrWait( bypassed );
                    result.getLaunchContexts().addAll( bypassed );
                }
            }
            result.getLaunchContexts().removeIf( context -> context.getLaunchedProcess() == null );
            for ( TaskLaunchContext context : result.getLaunchContexts() ) {
                result.getClaimedInstances().add( context.getTaskInstance().getInstanceEntry() );
            }
            return result;
        }
        catch ( MetaPersistenceException e ) {
            throw new TaskDispatchException( e );
        }
    }

    protected void pipeLaunchPreparedOrWait( Collection<TaskLaunchContext> contexts ) throws InstanceLaunchException, TaskDispatchException {
        // An unconsumed candidate stays in DepartureStandby. Only the consumer claims it.
        this.mTaskScheduler.taskDispatcher().pipeLaunchPrepared( contexts );
    }

    protected Collection<TaskLaunchContext> prepareBypassedLaunchContexts(
            Collection<InstanceEntry> instances, LocalDateTime scheduleTime, LaunchFeature launchFeature
    ) throws MetaPersistenceException {
        if ( instances == null || instances.isEmpty() ) {
            return List.of();
        }

        Collection<TaskLaunchContext> contexts = new ArrayList<>();
        Map<GUID, LaunchProvideTaskParam> params = new RavenTaskLaunchParamResolver( this.mTaskScheduler.taskInstrument() ).resolve( instances );
        for ( InstanceEntry instance : instances ) {
            if ( instance == null || instance.getGuid() == null ) {
                continue;
            }

            TaskInstanceStatus status = instance.getInstanceStatus();
            if ( status == TaskInstanceStatus.Running
                    || status == TaskInstanceStatus.ProcessCreating
                    || status == TaskInstanceStatus.ProcessStandby
                    || status == TaskInstanceStatus.Finished
                    || status == TaskInstanceStatus.Error
                    || status == TaskInstanceStatus.Killed ) {
                continue;
            }

            // Bypass waiting policy only. The processor must still win the database claim.
            this.log.warn(
                    "[InstantaneousDebugDepartureBypass] Instance `{}` did not pass departure gate, continue launching for manual/debug execution.",
                    instance.getGuid()
            );
            LocalDateTime actualScheduleTime = scheduleTime;
            if ( actualScheduleTime == null ) {
                actualScheduleTime = LocalDateTime.now();
            }
            TaskInstanceTransitionResult result = this.mTaskScheduler.taskInstanceLifecycleExaminer().transitCurrentRetryWithScheduleAndRuntimeFields(
                    instance.getGuid(), instance.getSequenceCnt(), instance.getRetryCnt(),
                    List.of(
                            TaskInstanceStatus.New,
                            TaskInstanceStatus.DependencyWait,
                            TaskInstanceStatus.ResourceWait,
                            TaskInstanceStatus.DepartureStandby
                    ),
                    TaskInstanceStatus.DepartureStandby,
                    TaskInstanceTransitionReason.InstantaneousBypass,
                    actualScheduleTime, null, null, null, null, "{}"
            );
            if ( !result.isSucceeded() ) {
                continue;
            }

            instance.setScheduleTime( actualScheduleTime );
            instance.setInstanceStatus( TaskInstanceStatus.DepartureStandby );

            LaunchFeature feature = new LaunchFeature();
            feature.mergeLaunchOptions( launchFeature );
            feature = this.provideLaunchFeature( params.get( instance.getGuid() ), feature );
            contexts.add( TaskLaunchContext.of(
                    new GenericRavenTaskInstance( instance, this.mTaskScheduler.taskInstrument() ),
                    feature
            ) );
        }
        return contexts;
    }

    protected LaunchFeature provideLaunchFeature( LaunchProvideTaskParam param, LaunchFeature launchFeature ) {
        return this.mTaskScheduler.taskLaunchFeatureProviderRegistry().apply(
                param,
                launchFeature
        );
    }

}
