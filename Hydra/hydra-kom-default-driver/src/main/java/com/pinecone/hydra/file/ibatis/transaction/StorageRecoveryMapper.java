package com.pinecone.hydra.file.ibatis.transaction;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.projection.ReservationState;
import com.pinecone.hydra.storage.transaction.source.StorageRecoveryManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
@IbatisDataAccessObject
public interface StorageRecoveryMapper extends StorageRecoveryManipulator {

    @Override
    Integer checkReclaims();

    @Override
    Integer checkReservations();

    @Override
    Integer checkSegments();

    @Override
    Long highOffset( @Param( "volume" ) GUID volume );

    @Override
    Boolean needsRecovery();

    @Override
    List<GUID> detachedFiles();

    @Override
    List<GUID> orphanIntents();

    @Override
    List<ReservationState> reservations();

    @Override
    List<GUID> overdrawnVolumes();
}
