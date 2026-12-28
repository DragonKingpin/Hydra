package com.pinecone.hydra.file.ibatis.transaction;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.source.JournalHandoffManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
@IbatisDataAccessObject
public interface JournalHandoffMapper extends JournalHandoffManipulator {

    @Override
    String lockName( @Param( "file" ) GUID file, @Param( "bucket" ) GUID bucket );

    @Override
    Integer fileExists( @Param( "file" ) GUID file );

    @Override
    Integer linked( @Param( "file" ) GUID file );

    @Override
    String lockReason( @Param( "bucket" ) GUID bucket, @Param( "file" ) GUID file );

    @Override
    Integer lockSegment(
            @Param( "bucket" ) GUID bucket, @Param( "operation" ) String operation,
            @Param( "file" ) GUID file );

    @Override
    int expireSegment( @Param( "file" ) GUID file, @Param( "bucket" ) GUID bucket );

    @Override
    int hold(
            @Param( "marker" ) String marker, @Param( "journal" ) GUID journal,
            @Param( "bucket" ) GUID bucket, @Param( "file" ) GUID file,
            @Param( "expected" ) String expected );

    @Override
    Integer reserved( @Param( "file" ) GUID file );

    @Override
    Integer hasArtifacts( @Param( "file" ) GUID file );

    @Override
    int finishItems( @Param( "bucket" ) GUID bucket, @Param( "file" ) GUID file, @Param( "marker" ) String marker );

    @Override
    int finishJournals( @Param( "bucket" ) GUID bucket, @Param( "file" ) GUID file, @Param( "marker" ) String marker );
}
