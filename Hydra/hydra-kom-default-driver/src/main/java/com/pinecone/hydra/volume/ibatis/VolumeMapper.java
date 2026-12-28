package com.pinecone.hydra.volume.ibatis;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.volume.core.VolumeMappingMode;
import com.pinecone.hydra.storage.volume.core.VolumeRecord;
import com.pinecone.hydra.storage.volume.core.VolumeStatus;
import com.pinecone.hydra.storage.volume.core.VolumeType;
import com.pinecone.hydra.storage.volume.source.VolumeManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
@IbatisDataAccessObject
public interface VolumeMapper extends VolumeManipulator {
    String lockVolume( @Param("guid") GUID guid );

    String lockPhysical( @Param("guid") GUID guid );

    int retireVolume( @Param("guid") GUID guid );

    int retirePhysical( @Param("guid") GUID guid );

    void retireSupportTrait( @Param("guid") GUID guid );

    void abortPendingFreeIntents( @Param("guid") GUID guid );

    void recordRetirement(
            @Param("volume") GUID volume,
            @Param("physical") GUID physical,
            @Param("type") String type
    );

    @Override
    void insert( VolumeRecord volumeRecord );

    @Override
    void update( VolumeRecord volumeRecord );

    @Override
    VolumeRecord get( @Param("guid") GUID guid );

    @Override
    List<VolumeRecord> listAll();

    @Override
    long count(
            @Param("name") String name,
            @Param("volumeType") VolumeType volumeType,
            @Param("mappingMode") VolumeMappingMode mappingMode,
            @Param("status") VolumeStatus status
    );

    @Override
    List<VolumeRecord> listPage(
            @Param("name") String name,
            @Param("volumeType") VolumeType volumeType,
            @Param("mappingMode") VolumeMappingMode mappingMode,
            @Param("status") VolumeStatus status,
            @Param("offset") int offset,
            @Param("limit") int limit
    );

    @Override
    void remove( @Param("guid") GUID guid );
}

