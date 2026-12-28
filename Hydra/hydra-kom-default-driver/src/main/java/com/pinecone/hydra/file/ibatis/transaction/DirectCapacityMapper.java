package com.pinecone.hydra.file.ibatis.transaction;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.projection.ReservationCursor;
import com.pinecone.hydra.storage.transaction.projection.ReservationOwner;
import com.pinecone.hydra.storage.transaction.projection.VolumeUsage;
import com.pinecone.hydra.storage.transaction.source.DirectCapacityManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
@IbatisDataAccessObject
public interface DirectCapacityMapper extends DirectCapacityManipulator {

    @Override
    VolumeUsage lockUsage( @Param( "volume" ) GUID volume );

    @Override
    Long reservedBytes( @Param( "volume" ) GUID volume );

    @Override
    Integer occupied( @Param( "file" ) GUID file, @Param( "key" ) String key, @Param( "volume" ) GUID volume );

    @Override
    int reserve(
            @Param( "reservation" ) GUID reservation, @Param( "volume" ) GUID volume,
            @Param( "file" ) GUID file, @Param( "chunk" ) GUID chunk, @Param( "key" ) String key,
            @Param( "length" ) long length );

    @Override
    int recordGrowth( @Param( "event" ) String event, @Param( "bytes" ) long bytes, @Param( "volume" ) GUID volume );

    @Override
    int commitUsage( @Param( "bytes" ) long bytes, @Param( "volume" ) GUID volume );

    @Override
    int commitPhysicalUsage( @Param( "bytes" ) long bytes, @Param( "volume" ) GUID volume );

    @Override
    Long committedBytes( @Param( "volume" ) GUID volume );

    @Override
    ReservationOwner lockOwner( @Param( "reservation" ) GUID reservation, @Param( "volume" ) GUID volume );

    @Override
    Long publishedLength( @Param( "reservation" ) GUID reservation );

    @Override
    int consume( @Param( "reservation" ) GUID reservation );

    @Override
    Integer locationExists(
            @Param( "volume" ) GUID volume, @Param( "key" ) String key,
            @Param( "reservation" ) GUID reservation );

    @Override
    int review( @Param( "reservation" ) GUID reservation );

    @Override
    int discard(
            @Param( "reservation" ) GUID reservation, @Param( "volume" ) GUID volume,
            @Param( "key" ) String key );

    @Override
    String owner(
            @Param( "location" ) GUID location, @Param( "volume" ) GUID volume, @Param( "key" ) String key,
            @Param( "chunk" ) GUID chunk, @Param( "length" ) long length );

    @Override
    int unlink(
            @Param( "location" ) GUID location, @Param( "volume" ) GUID volume,
            @Param( "chunk" ) GUID chunk, @Param( "key" ) String key, @Param( "length" ) long length );

    @Override
    int rollbackItem( @Param( "journal" ) GUID journal, @Param( "location" ) GUID location );

    @Override
    int cancel(
            @Param( "reservation" ) GUID reservation, @Param( "volume" ) GUID volume,
            @Param( "file" ) String file, @Param( "chunk" ) GUID chunk, @Param( "key" ) String key,
            @Param( "length" ) long length );

    @Override
    Integer exists( @Param( "reservation" ) GUID reservation );

    @Override
    Long publishedBytes( @Param( "volume" ) GUID volume );

    @Override
    Integer pending( @Param( "volume" ) GUID volume );

    @Override
    List<ReservationCursor> page( @Param( "after" ) long after );

    @Override
    List<ReservationCursor> expired( @Param( "seconds" ) int seconds );

    @Override
    int touch( @Param( "reservation" ) GUID reservation );
}
