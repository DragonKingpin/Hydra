package com.pinecone.hydra.storage.file;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.framework.system.Nullable;
import com.pinecone.hydra.storage.bucket.BucketInstrument;
import com.pinecone.hydra.storage.bucket.purge.BucketPurgeProgressListener;
import com.pinecone.hydra.storage.bucket.purge.BucketPurgeReport;
import com.pinecone.hydra.storage.file.entity.FSNodeAllotment;
import com.pinecone.hydra.storage.file.entity.FileNode;
import com.pinecone.hydra.storage.file.entity.FileTreeNode;
import com.pinecone.hydra.storage.file.entity.Folder;
import com.pinecone.hydra.unit.imperium.entity.HardlinkEntry;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.file.fat.FatChunkInstrument;
import com.pinecone.hydra.storage.file.fat.entity.FileChunk;
import com.pinecone.hydra.storage.file.fat.entity.FileChunkLocation;
import com.pinecone.hydra.storage.file.fat.service.ChunkSlice;
import com.pinecone.hydra.storage.file.query.FileChildPage;
import com.pinecone.hydra.storage.file.query.FileChildQuery;
import com.pinecone.hydra.storage.file.source.FileMasterManipulator;
import com.pinecone.hydra.storage.file.remove.ParentPruneMode;
import com.pinecone.hydra.storage.file.transmit.channel.UFileChannel;
import com.pinecone.hydra.storage.file.transmit.channel.UFileOpenOption;
import com.pinecone.hydra.storage.volume.VolumeManager;
import com.pinecone.hydra.system.ko.kom.ReparseKOMTree;
import com.pinecone.hydra.unit.imperium.entity.EntityNode;
import com.pinecone.hydra.unit.imperium.entity.ReparseLinkNode;
import com.pinecone.hydra.unit.imperium.entity.TreeNode;

import com.pinecone.hydra.storage.file.mutation.FileMutationObserver;
import com.pinecone.hydra.storage.file.mutation.FileNamespaceInstrument;
import java.io.IOException;
import java.util.List;
import java.util.function.BiConsumer;

public interface KOMFileSystem extends ReparseKOMTree {
    FileNamespaceInstrument namespaceInstrument();

    default FileMutationObserver mutations() {
        return FileMutationObserver.DISABLED;
    }

    default void registerMutationObserver( FileMutationObserver observer ) {
        throw new UnsupportedOperationException( "File mutation observation unavailable." );
    }

    FileSystemConfig  KernelFileSystemConfig = new KernelFileSystemConfig();

    BucketInstrument bucketInstrument();


    @Override
    String getPath( GUID guid );

    @Override
    String getFullName( GUID guid );

    @Override
    GUID put( TreeNode treeNode );

    @Override
    FileTreeNode get(GUID guid );

    @Override
    FileTreeNode get( GUID guid, int depth );

    void update( FileTreeNode node);

    @Override
    FileTreeNode getAsRootDepth( GUID guid );

    FileNode getFileNode(GUID guid );

    Folder getFolder(GUID guid );

    @Override
    GUID queryGUIDByPath( String path );

    @Override
    GUID queryGUIDByFN  ( String fullName );

    @Override
    FileSystemConfig getConfig();


    //todo update方法

    @Override
    void remove( GUID guid );

    @Override
    void removeReparseLink( GUID guid );


    @Override
    List<TreeNode > getChildren( GUID guid );

    FileChildPage fetchChildren( GUID parentGuid, FileChildQuery query );

    FileChildPage fetchChildren( String path, FileChildQuery query );

    List<HardlinkEntry> listHardlinks( String keyword, int offset, int limit );

    long countHardlinks( String keyword );

    @Override
    void rename( GUID guid, String name );

    default void rename( String path, String name ) {
        this.rename( this.assertPath( path ), name );
    }

    @Override
    default GUID assertPath( String path, String pathType ) throws IllegalArgumentException {
        GUID guid      = this.queryGUIDByPath( path );
        if( guid == null ) {
            throw new IllegalArgumentException( "Undefined " + pathType + " '" + path + "'" );
        }

        return guid;
    }

    @Override
    default GUID assertPath( String path ) throws IllegalArgumentException {
        return this.assertPath( path, "path" );
    }

    List<TreeNode > getAllTreeNode();



    /** 断言，确保节点唯一拥有关系*/
    @Override
    void affirmOwnedNode( GUID parentGuid, GUID childGuid  );

    FileNode  affirmFileNode( String path );

    Folder    affirmFolder( String path);

    ElementNode affirmFolderElement( String path );

    default Folder affirmPublicationParent( String path, GUID bucket, BiConsumer<String, Folder> created ) {
        throw new UnsupportedOperationException( "Deferred publication is not available." );
    }

    @Override
    void newHardLink    ( GUID sourceGuid, GUID targetGuid );

    /** set affinityParentGuid for child.*/
    void setDataAffinityGuid ( GUID childGuid, GUID affinityParentGuid  );

    default void setDataAffinity ( String childPath, String parentPath ) {
        GUID childGuid      = this.assertPath( childPath );
        GUID parentGuid     = this.assertPath( parentPath );
        if( childGuid == parentGuid ) {
            throw new IllegalArgumentException( "Cyclic path detected '" + childPath + "'" );
        }

        this.setDataAffinityGuid( childGuid, parentGuid );
    }

    Object querySelector                  ( String szSelector );

    ElementNode queryElement(String path);

    void removeRegularFile( String path, GUID expected, VolumeManager volumes );

    default void removeRegularFile( String path, GUID expected, VolumeManager volumes, ParentPruneMode mode ) {
        if ( mode != ParentPruneMode.KEEP ) {
            throw new UnsupportedOperationException( "Conditional parent removal is unavailable." );
        }
        this.removeRegularFile( path, expected, volumes );
    }

    void invalidateFilePath( String path, GUID guid );

    @Override
    void remove(String path);

    void remove( String path, VolumeManager volumeManager );

    void remove( GUID guid, VolumeManager volumeManager );

    BucketPurgeReport purgeBucket( GUID bucketGuid, VolumeManager volumeManager, @Nullable BucketPurgeProgressListener listener );

    default BucketPurgeReport purgeBucket( GUID bucketGuid, VolumeManager volumeManager ) {
        return this.purgeBucket( bucketGuid, volumeManager, null );
    }

    BucketPurgeReport formatBucket( GUID bucketGuid, VolumeManager volumeManager, @Nullable BucketPurgeProgressListener listener );

    default BucketPurgeReport formatBucket( GUID bucketGuid, VolumeManager volumeManager ) {
        return this.formatBucket( bucketGuid, volumeManager, null );
    }

    @Override
    EntityNode queryNode(String path);

    @Override
    ReparseLinkNode queryReparseLink(String path);

    List<TreeNode> selectByName(String name);

    /**
     * Relocates an internal UOFS node by GUID. Product copy/move flows should use
     * UofsTransferService so task state, progress, and safety checks stay centralized.
     */
    void relocateNode( GUID sourceGuid, GUID targetParentGuid, @Nullable String newName );

    /**
     * Legacy synchronous tree move. Product flows should use UofsTransferService.
     */
    @Deprecated
    void moveTo(String sourcePath, String destinationPath);

    /**
     * Legacy synchronous tree move. Product flows should use UofsTransferService.
     */
    @Deprecated
    void move(String sourcePath, String destinationPath);

    /**
     * Legacy synchronous copy. Product flows should use UofsTransferService.
     */
    @Deprecated
    void copy(String sourcePath, String destinationPath, VolumeManager volumeManager) throws IOException;

    /**
     * Legacy native copy shortcut. Product flows should use UofsTransferService.
     */
    @Deprecated
    void directCopy( String sourcePath, String destinationPath ) throws IOException;

    @Override
    List<FileTreeNode> fetchRoot();

    FileChildPage fetchRoot( FileChildQuery query );

    long countRoot( FileChildQuery query );

    Object querySelectorJ(String szSelector);

    List querySelectorAll(String szSelector);

    FSNodeAllotment getFSNodeAllotment();

    List<FileChunk> getChunksByFileGuid( GUID fileGuid );

    List<FileChunkLocation> getChunkLocations( GUID chunkGuid );

    List<ChunkSlice> fetchChunkSlices( GUID fileGuid, long offset, long length );

    long countFileChunks( GUID fileGuid );

    void deleteFileChunks( GUID fileGuid );

    default UFileChannel open( String path, UFileOpenOption option ) throws IOException {
        throw new UnsupportedOperationException( "UOFS channel open requires a Titan VolumeManager in this round" );
    }

    UFileChannel open(
            String path,
            UFileOpenOption option,
            VolumeManager volumeManager
    ) throws IOException;

    default UFileChannel open( FileNode fileNode, UFileOpenOption option ) throws IOException {
        throw new UnsupportedOperationException( "UOFS channel open requires a Titan VolumeManager in this round" );
    }

    UFileChannel open(
            FileNode fileNode,
            UFileOpenOption option,
            VolumeManager volumeManager
    ) throws IOException;

    FileMasterManipulator  getFileMasterManipulator();

    FatChunkInstrument getFatChunkInstrument();

    void renameFile( String filePath, String newFileName );
}
