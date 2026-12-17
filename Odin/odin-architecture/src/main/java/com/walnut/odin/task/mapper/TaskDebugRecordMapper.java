package com.walnut.odin.task.mapper;

import java.util.List;
import java.util.Collection;
import java.util.Map;

import org.apache.ibatis.annotations.Param;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.task.kom.instance.InstanceEntry;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import com.walnut.odin.conduct.schedule.entity.TaskInstantaneousContext;

@IbatisDataAccessObject
public interface TaskDebugRecordMapper {

    void insert( @Param( "guid" ) GUID guid, @Param( "entry" ) InstanceEntry entry, @Param( "context" ) TaskInstantaneousContext context );

    Map<String, Object> find( @Param( "instanceGuid" ) GUID instanceGuid );

    List<Map<String, Object>> findLaunchContexts( @Param( "instanceGuids" ) Collection<GUID> instanceGuids );

    List<Map<String, Object>> list( @Param( "query" ) Map<String, Object> query );

    long count( @Param( "query" ) Map<String, Object> query );

    List<Map<String, Object>> pending( @Param( "status" ) String szStatus );

    int bind( @Param( "record" ) Map<String, Object> record );
}
