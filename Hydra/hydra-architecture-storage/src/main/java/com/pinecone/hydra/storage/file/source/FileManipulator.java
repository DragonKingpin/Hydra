package com.pinecone.hydra.storage.file.source;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.file.entity.FileNode;
import com.pinecone.hydra.system.ko.dao.GUIDNameManipulator;

import java.util.List;

public interface FileManipulator extends GUIDNameManipulator {
    FileNode getFileNode(GUID guid, ElementNode element);
    void insert( FileNode fileNode );
    void remove( GUID guid );
    FileNode getFileNodeByGuid(GUID guid);

    List<GUID > getGuidsByName(String name );

    List<GUID > getGuidsByNameID( String name, GUID guid );

    List<GUID > dumpGuid();

    long countByBucketGuid( GUID bucketGuid );

    List<GUID> listGuidsByBucketGuid( GUID bucketGuid, GUID lastGuid, int limit );

    void deleteByBucketGuid( GUID bucketGuid );

    void update( FileNode fileNode );

    /** Detached files are invisible to the tree until the final edge is published. */
    Long lockParent( GUID guid );

    void insertDetachedNode( GUID guid, GUID bucketGuid, String type );

    int publishNewFile( GUID guid, GUID parent, GUID bucket, String name );

    int replaceFile( GUID guid, GUID parent, GUID bucket, String name, GUID previous,
                     long length, long checksum, long crc32 );

    boolean isDetached( GUID guid, GUID bucket );

    List<GUID> abandonedFiles( GUID bucket, String prefix );

    void rename( GUID guid, String newName );

}
