package com.pinecone.hydra.file.ibatis.transaction;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.projection.FolderEntry;
import com.pinecone.hydra.storage.transaction.projection.FolderOwner;
import com.pinecone.hydra.storage.transaction.source.FileNamespaceManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
@IbatisDataAccessObject
public interface FileNamespaceMapper extends FileNamespaceManipulator {

    @Override
    List<FolderEntry> page(
            @Param( "parent" ) GUID parent, @Param( "after" ) long after, @Param( "limit" ) int limit );

    @Override
    List<FolderEntry> children( @Param( "parents" ) List<GUID> parents, @Param( "limit" ) int limit );

    @Override
    Long lockFolder( @Param( "folder" ) GUID folder, @Param( "bucket" ) GUID bucket, @Param( "name" ) String name );

    @Override
    List<FolderOwner> lockOwners( @Param( "folder" ) GUID folder );

    @Override
    Integer lockPath( @Param( "bucket" ) GUID bucket, @Param( "folder" ) GUID folder, @Param( "path" ) String path );

    @Override
    Integer lockChild( @Param( "folder" ) GUID folder );

    @Override
    int unlink( @Param( "folder" ) GUID folder, @Param( "parent" ) String parent );

    @Override
    int deleteFolder( @Param( "folder" ) GUID folder, @Param( "bucket" ) GUID bucket );

    @Override
    int deleteNode( @Param( "folder" ) GUID folder, @Param( "bucket" ) GUID bucket );

    @Override
    int invalidatePaths( @Param( "folder" ) GUID folder, @Param( "bucket" ) GUID bucket );

    @Override
    Integer lockReadyMount( @Param( "mount" ) String mount );

    @Override
    Integer lockReadyFile( @Param( "file" ) String file );

    @Override
    int updateMount(
            @Param( "config" ) String config, @Param( "mount" ) GUID mount,
            @Param( "expected" ) String expected );
}
