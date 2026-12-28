package com.pinecone.hydra.file.ibatis.transaction;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.projection.ChunkExtent;
import com.pinecone.hydra.storage.transaction.source.FatCompositionManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
@IbatisDataAccessObject
public interface FatCompositionMapper extends FatCompositionManipulator {

    @Override
    int promoteDetached( @Param( "file" ) GUID file, @Param( "bucket" ) GUID bucket, @Param( "size" ) long size );

    @Override
    int consumeSegment( @Param( "segment" ) String segment, @Param( "file" ) GUID file );

    @Override
    List<ChunkExtent> readChunks( @Param( "file" ) GUID file, @Param( "bucket" ) GUID bucket );

    @Override
    int rebindChunks(
            @Param( "target" ) GUID target, @Param( "indexDelta" ) long indexDelta,
            @Param( "offsetDelta" ) long offsetDelta, @Param( "file" ) GUID file,
            @Param( "bucket" ) GUID bucket );

    @Override
    int deleteSourceFile( @Param( "file" ) GUID file, @Param( "bucket" ) GUID bucket );

    @Override
    int deleteSourceNode( @Param( "file" ) GUID file, @Param( "bucket" ) GUID bucket );

    @Override
    int consumeReserved( @Param( "segment" ) String segment, @Param( "file" ) GUID file );

    @Override
    int publishSize(
            @Param( "size" ) long size, @Param( "checksum" ) long checksum, @Param( "crc" ) long crc,
            @Param( "file" ) GUID file );
}
