package com.pinecone.hydra.file.ibatis.transaction;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.projection.ReclaimCandidate;
import com.pinecone.hydra.storage.transaction.source.FileReclaimManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
@IbatisDataAccessObject
public interface FileReclaimMapper extends FileReclaimManipulator {

    @Override
    int stage(
            @Param( "id" ) String id, @Param( "bucket" ) GUID bucket, @Param( "file" ) GUID file,
            @Param( "hours" ) int hours );

    @Override
    int publishStage( @Param( "file" ) GUID file, @Param( "bucket" ) GUID bucket );

    @Override
    int retire(
            @Param( "id" ) String id, @Param( "bucket" ) GUID bucket, @Param( "file" ) GUID file,
            @Param( "operation" ) GUID operation, @Param( "reason" ) String reason );

    @Override
    int expireLeases();

    @Override
    int resumeStaging();

    @Override
    Long highWater();

    @Override
    List<ReclaimCandidate> due(
            @Param( "after" ) long after, @Param( "through" ) long through, @Param( "limit" ) int limit );

    @Override
    int claim(
            @Param( "token" ) String token, @Param( "seconds" ) int seconds, @Param( "file" ) GUID file,
            @Param( "abandoned" ) boolean abandoned );

    @Override
    GUID owner( @Param( "file" ) GUID file, @Param( "token" ) String token );

    @Override
    int defer( @Param( "seconds" ) int seconds, @Param( "file" ) GUID file, @Param( "token" ) String token );

    @Override
    int retry(
            @Param( "attempts" ) int attempts, @Param( "seconds" ) int seconds,
            @Param( "error" ) String error, @Param( "file" ) GUID file, @Param( "token" ) String token );

    @Override
    Long lockClaim( @Param( "file" ) GUID file, @Param( "token" ) String token );

    @Override
    Integer lockStaged( @Param( "bucket" ) GUID bucket, @Param( "file" ) GUID file );

    @Override
    Integer conflictingOwner( @Param( "file" ) GUID file, @Param( "bucket" ) GUID bucket );

    @Override
    int review( @Param( "file" ) GUID file, @Param( "token" ) String token );

    @Override
    int finish( @Param( "file" ) GUID file, @Param( "token" ) String token );
}
