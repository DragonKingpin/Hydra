package com.pinecone.hydra.file.ibatis.transaction;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.source.BucketLifecycleManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
@IbatisDataAccessObject
public interface BucketLifecycleMapper extends BucketLifecycleManipulator {

    @Override
    Integer activeJournal( @Param( "bucket" ) GUID bucket );

    @Override
    Integer stagedSegments( @Param( "bucket" ) GUID bucket );

    @Override
    Integer pendingReclaims( @Param( "bucket" ) GUID bucket );

    @Override
    Integer pendingReservations( @Param( "bucket" ) GUID bucket );

    @Override
    Integer activeTransfers( @Param( "bucket" ) GUID bucket );

    @Override
    String lockStatus( @Param( "bucket" ) GUID bucket );

    @Override
    String lockTaskOwner( @Param( "bucket" ) GUID bucket, @Param( "marker" ) String marker );

    @Override
    int supersedeTask(
            @Param( "replacement" ) String replacement, @Param( "bucket" ) GUID bucket,
            @Param( "operation" ) String operation, @Param( "marker" ) String marker );

    @Override
    int admitTask(
            @Param( "marker" ) String marker, @Param( "task" ) GUID task, @Param( "bucket" ) GUID bucket,
            @Param( "operation" ) String operation );

    @Override
    int changeStatus(
            @Param( "status" ) String status, @Param( "bucket" ) GUID bucket,
            @Param( "expected" ) String expected );

    @Override
    int finishTask(
            @Param( "done" ) long done, @Param( "total" ) long total, @Param( "task" ) GUID task,
            @Param( "bucket" ) GUID bucket, @Param( "marker" ) String marker );

    @Override
    String lockVolumeStatus( @Param( "bucket" ) GUID bucket, @Param( "volume" ) GUID volume );

    @Override
    Integer failedTask(
            @Param( "bucket" ) GUID bucket, @Param( "operation" ) String operation,
            @Param( "marker" ) String marker );

    @Override
    Long reservationCount( @Param( "volume" ) GUID volume );
}
