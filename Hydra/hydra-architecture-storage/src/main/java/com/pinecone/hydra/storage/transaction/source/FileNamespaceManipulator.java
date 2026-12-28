package com.pinecone.hydra.storage.transaction.source;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.transaction.projection.FolderEntry;
import com.pinecone.hydra.storage.transaction.projection.FolderOwner;
import java.util.List;

public interface FileNamespaceManipulator extends Pinenut {

    List<FolderEntry> page( GUID parent, long after, int limit );

    List<FolderEntry> children( List<GUID> parents, int limit );

    Long lockFolder( GUID folder, GUID bucket, String name );

    List<FolderOwner> lockOwners( GUID folder );

    Integer lockPath( GUID bucket, GUID folder, String path );

    Integer lockChild( GUID folder );

    int unlink( GUID folder, String parent );

    int deleteFolder( GUID folder, GUID bucket );

    int deleteNode( GUID folder, GUID bucket );

    int invalidatePaths( GUID folder, GUID bucket );

    Integer lockReadyMount( String mount );

    Integer lockReadyFile( String file );

    int updateMount( String config, GUID mount, String expected );
}
