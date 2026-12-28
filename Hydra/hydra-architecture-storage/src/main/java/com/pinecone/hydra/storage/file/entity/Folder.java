package com.pinecone.hydra.storage.file.entity;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.KOMFileSystem;

import java.util.List;
import java.util.Map;
import java.util.Set;

public interface Folder extends ElementNode {
    void setNodeAttribute(FileSystemAttributes attributes);

    Map<String, FileTreeNode> getChildren();

    List<GUID > fetchChildrenGuids();

    void setChildrenGuids( List<GUID> contentGuids, int depth );

    List<FileTreeNode > listItem();


    void put ( String key, FileTreeNode val );

    void remove ( String key );

    void put ( ElementNode child );

    Folder createFolder( String name );

    Symbolic createInternalSymbolic( String name, String reparsedPoint );

    ExternalSymbolic createExternalSymbolic( String name, String reparsedPoint );

    default ExternalSymbolic createExternalSymbolic( String name, String reparsedPoint, String szConfig ) {
        if ( szConfig != null ) {
            throw new UnsupportedOperationException( "Mount configuration is unavailable." );
        }
        return this.createExternalSymbolic( name, reparsedPoint );
    }

    KOMFileSystem getFileTree();

    boolean containsKey  ( String key );


    boolean isEmpty();

    @Override
    default Folder evinceFolder() {
        return this;
    }

    Set<String > keySet();

    Set<Map.Entry<String,FileTreeNode>> entrySet();

    void copyTo(GUID destinationGuid);
    void copyNamespaceMetaTo(GUID destinationGuid);
    long TotalFolderSize();

    String getPath();

    void setPath( String path );

    Integer getSyncState();

    void setSyncState( Integer syncState );

}
