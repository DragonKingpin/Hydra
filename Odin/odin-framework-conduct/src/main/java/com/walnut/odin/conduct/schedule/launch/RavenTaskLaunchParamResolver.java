package com.walnut.odin.conduct.schedule.launch;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.task.kom.instance.InstanceEntry;
import com.walnut.odin.task.CentralizedTaskInstrument;
import com.walnut.odin.task.TaskInstantiationScenario;
import com.walnut.odin.task.launch.LaunchProvideTaskParam;
import com.walnut.odin.task.mapper.TaskDebugRecordMapper;

/** Restores launch identity before providers run, including redispatch after restart. */
public class RavenTaskLaunchParamResolver {

    protected final CentralizedTaskInstrument mTaskInstrument;

    public RavenTaskLaunchParamResolver( CentralizedTaskInstrument taskInstrument ) {
        this.mTaskInstrument = taskInstrument;
    }

    public Map<GUID, LaunchProvideTaskParam> resolve( Collection<InstanceEntry> instances ) {
        Map<GUID, LaunchProvideTaskParam> params = new LinkedHashMap<>();
        if ( instances == null || instances.isEmpty() ) {
            return params;
        }

        List<GUID> guids = new ArrayList<>();
        Map<String, LaunchProvideTaskParam> index = new LinkedHashMap<>();
        for ( InstanceEntry instance : instances ) {
            if ( instance == null || instance.getGuid() == null ) {
                continue;
            }
            LaunchProvideTaskParam param = LaunchProvideTaskParam.from( instance );
            params.put( instance.getGuid(), param );
            index.put( instance.getGuid().toString(), param );
            guids.add( instance.getGuid() );
        }
        if ( guids.isEmpty() ) {
            return params;
        }

        this.bindDebugContexts( index, this.findDebugContexts( guids ) );
        return params;
    }

    protected List<Map<String, Object>> findDebugContexts( Collection<GUID> instanceGuids ) {
        return this.mTaskInstrument.getRavenTaskMasterManipulator().transaction().required(
                scope -> scope.mapper( TaskDebugRecordMapper.class ).findLaunchContexts( instanceGuids )
        );
    }

    protected void bindDebugContexts( Map<String, LaunchProvideTaskParam> params, List<Map<String, Object>> records ) {
        for ( Map<String, Object> record : records ) {
            LaunchProvideTaskParam param = params.get( String.valueOf( record.get( "instanceGuid" ) ) );
            if ( param == null ) {
                throw new IllegalStateException( "Debug identity does not match the launch batch." );
            }
            param.setInstantiationScenario( TaskInstantiationScenario.DEBUG );
            param.setRenderTime( (String) record.get( "renderTime" ) );
            param.setDebugSource( (String) record.get( "sourceRef" ) );
            param.setResultProvider( (String) record.get( "resultProvider" ) );
        }
    }
}
