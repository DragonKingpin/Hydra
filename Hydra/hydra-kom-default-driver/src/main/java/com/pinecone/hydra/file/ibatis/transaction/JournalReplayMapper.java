package com.pinecone.hydra.file.ibatis.transaction;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.source.JournalReplayManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
@IbatisDataAccessObject
public interface JournalReplayMapper extends JournalReplayManipulator {

    @Override
    int restoreImage(
            @Param( "size" ) long size, @Param( "logical" ) long logical,
            @Param( "physical" ) long physical, @Param( "checksum" ) long checksum,
            @Param( "crc" ) long crc, @Param( "file" ) GUID file, @Param( "bucket" ) GUID bucket );

    @Override
    Integer hasSuccessor( @Param( "file" ) GUID file, @Param( "after" ) long after );

    @Override
    int rollbackItems( @Param( "journal" ) GUID journal );

    @Override
    int finish(
            @Param( "status" ) String status, @Param( "commit" ) boolean commit,
            @Param( "journal" ) GUID journal, @Param( "file" ) GUID file, @Param( "bucket" ) GUID bucket,
            @Param( "expected" ) String expected );

    @Override
    int removeLocation(
            @Param( "location" ) GUID location, @Param( "chunk" ) GUID chunk,
            @Param( "bucket" ) GUID bucket );

    @Override
    int removeChunk( @Param( "chunk" ) GUID chunk, @Param( "bucket" ) GUID bucket, @Param( "file" ) GUID file );

    @Override
    Long highWater();

    @Override
    List<GUID> pending( @Param( "after" ) long after, @Param( "through" ) long through );

    @Override
    int markBlocked(
            @Param( "error" ) String error, @Param( "journal" ) GUID journal,
            @Param( "expected" ) String expected );
}
