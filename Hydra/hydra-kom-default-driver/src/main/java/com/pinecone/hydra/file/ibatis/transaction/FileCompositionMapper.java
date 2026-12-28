package com.pinecone.hydra.file.ibatis.transaction;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.staging.StagingFileSegment;
import com.pinecone.hydra.storage.transaction.source.FileCompositionManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
@IbatisDataAccessObject
public interface FileCompositionMapper extends FileCompositionManipulator {

    @Override
    String binding( @Param( "operation" ) String operation, @Param( "bucket" ) GUID bucket );

    @Override
    int begin(
            @Param( "operation" ) String operation, @Param( "bucket" ) GUID bucket,
            @Param( "path" ) String path, @Param( "binding" ) String binding );

    @Override
    String lockState(
            @Param( "operation" ) String operation, @Param( "bucket" ) GUID bucket,
            @Param( "path" ) String path );

    @Override
    StagingFileSegment lastSegment( @Param( "operation" ) String operation, @Param( "bucket" ) GUID bucket );

    @Override
    int recordParents( @Param( "binding" ) String binding, @Param( "operation" ) String operation );

    @Override
    int insertSegment(
            @Param( "segment" ) String segment, @Param( "operation" ) String operation,
            @Param( "bucket" ) GUID bucket, @Param( "storage" ) String storage, @Param( "file" ) GUID file,
            @Param( "key" ) String key, @Param( "identity" ) String identity,
            @Param( "offset" ) long offset, @Param( "length" ) long length,
            @Param( "status" ) String status, @Param( "hours" ) int hours );

    @Override
    StagingFileSegment segment(
            @Param( "operation" ) String operation, @Param( "bucket" ) GUID bucket,
            @Param( "segment" ) String segment );

    @Override
    int seal(
            @Param( "segment" ) String segment, @Param( "operation" ) String operation,
            @Param( "bucket" ) GUID bucket );

    @Override
    int reserve(
            @Param( "segment" ) String segment, @Param( "operation" ) String operation,
            @Param( "bucket" ) GUID bucket );

    @Override
    List<StagingFileSegment> segments(
            @Param( "operation" ) String operation, @Param( "bucket" ) GUID bucket,
            @Param( "reserved" ) boolean reserved );

    @Override
    int claimPublication( @Param( "receipt" ) String receipt, @Param( "operation" ) String operation );

    @Override
    int recordAttribute( @Param( "attribute" ) String attribute, @Param( "operation" ) String operation );

    @Override
    String externalAttribute(
            @Param( "bucket" ) GUID bucket, @Param( "file" ) GUID file, @Param( "path" ) String path );

    @Override
    String fileAttribute( @Param( "file" ) GUID file );

    @Override
    int commitPublication(
            @Param( "file" ) GUID file, @Param( "operation" ) String operation,
            @Param( "expected" ) String expected );

    @Override
    String publicationProof(
            @Param( "operation" ) String operation, @Param( "bucket" ) GUID bucket,
            @Param( "path" ) String path );

    @Override
    int releaseReservations( @Param( "operation" ) String operation );

    @Override
    int deleteSegment( @Param( "segment" ) String segment, @Param( "operation" ) String operation );

    @Override
    int abort( @Param( "operation" ) String operation );
}
