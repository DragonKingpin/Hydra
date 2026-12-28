package com.pinecone.hydra.file.ibatis;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.unit.imperium.LinkedType;
import com.pinecone.hydra.unit.imperium.source.TireOwnerManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

import java.util.List;
@Mapper
@IbatisDataAccessObject
public interface FileOwnerMapper extends TireOwnerManipulator {
    void insertRootNode(@Param("guid")  GUID guid, @Param("linkedType") LinkedType linkedType );

    // Do not reattach a child to a parent already pruned by another publisher.
    @Override
    default void insertOwnedNode( GUID targetGuid, GUID parentGuid ) {
        if ( parentGuid == null || com.pinecone.ulf.util.guid.GUIDs.Dummy128().equals( parentGuid ) ) {
            TireOwnerManipulator.super.insertOwnedNode( targetGuid, parentGuid );
        }
        else if ( this.insertUnderFolder( targetGuid, parentGuid ) != 1 ) {
            throw new IllegalStateException( "Parent disappeared during attachment." );
        }
    }

    @Insert("INSERT INTO hydra_uofs_node_tree (guid,bucket_guid,parent_guid,linked_type) "
            + "SELECT n.guid,n.bucket_guid,p.guid,'Owned' FROM hydra_uofs_nodes n "
            + "JOIN hydra_uofs_folders p ON p.guid=#{parent} WHERE n.guid=#{child} FOR UPDATE")
    int insertUnderFolder( @Param("child") GUID child, @Param("parent") GUID parent );

    void insert( @Param("targetGuid") GUID targetGuid, @Param("parentGuid") GUID parentGUID, @Param("linkedType") LinkedType linkedType );



    void update( @Param("targetGuid") GUID targetGuid, @Param("parentGuid") GUID parentGUID, @Param("linkedType") LinkedType linkedType );

    void updateParentGuid( @Param("targetGuid") GUID targetGuid, @Param("parentGuid") GUID parentGUID );

    void updateLinkedType( @Param("targetGuid") GUID targetGuid, @Param("linkedType") LinkedType linkedType );



    void remove( @Param("subordinateGuid") GUID subordinateGuid, @Param("ownerGuid") GUID ownerGuid );

    void removeBySubordinate( GUID subordinateGuid );

//    void removeByOwner(GUID ownerGuid);

    GUID getOwner( GUID subordinateGuid );

    List<GUID > getSubordinates( GUID guid );


    void setLinkedType( @Param("sourceGuid") GUID sourceGuid, @Param("targetGuid") GUID targetGuid, @Param("linkedType") LinkedType linkedType );

    LinkedType getLinkedType( @Param("childGuid") GUID childGuid,@Param("parentGuid") GUID parentGuid );
}
