package com.pinecone.hydra.storage.file;

import com.pinecone.hydra.storage.file.reclaim.FileReclaimer;
import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.UserDefinedFileAttributeView;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.bucket.Bucket;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.file.entity.FileNode;
import com.pinecone.hydra.storage.file.entity.GenericFileNode;
import com.pinecone.hydra.storage.file.external.ExternalFile;
import com.pinecone.hydra.storage.file.external.ArchNativeExternalFileObject;
import com.pinecone.hydra.storage.file.external.GenericNativeExternalFile;
import com.pinecone.hydra.storage.file.external.NativeExternalFileChannel;
import com.pinecone.hydra.storage.file.remove.WindowsDirectory;
import com.pinecone.hydra.storage.file.external.NativeFileIdentity;
import com.pinecone.hydra.storage.file.source.FileManipulator;
import com.pinecone.hydra.storage.file.transmit.channel.UFileChannel;
import com.pinecone.hydra.storage.file.transmit.channel.UFileOpenOption;
import com.pinecone.hydra.storage.volume.VolumeManager;
import com.pinecone.hydra.system.ko.UOIUtils;

/** A single-use staging handle. The target remains untouched until publish(). */
public final class UofsPublication implements AutoCloseable {
    // Both native transfers and the object provider publish into the same namespace.
    private static final ReentrantReadWriteLock NAMESPACE = new ReentrantReadWriteLock( true );

    public static ReentrantReadWriteLock namespace() {
        return NAMESPACE;
    }

    private static final Logger LOG = Logger.getLogger( UofsPublication.class.getName() );
    private static final String PREFIX = ".uofs-stage-";
    private static final ConcurrentMap<GUID, ReentrantLock> VOLUMES = new ConcurrentHashMap<>();

    private static final String OWNER = "uofs.staging.owner";
    private static final Set<Path> ACTIVE = ConcurrentHashMap.newKeySet();

    private final KOMFileSystem fs;
    private final VolumeManager volumes;
    private final Bucket bucket;
    private final String path;
    private final Path nativeTarget;
    private final ReentrantLock allocation;
    private Path temporary;
    private String mszTemporaryKey;
    private GenericFileNode detached;
    private boolean published;

    public UofsPublication( KOMFileSystem fs, VolumeManager volumes, Bucket bucket, String path ) throws IOException {
        this.fs = fs;
        this.volumes = volumes;
        this.bucket = bucket;
        this.path = path;
        ElementNode current = fs.queryElement( path );
        if ( current instanceof ExternalFile ) {
            this.nativeTarget = ( (ExternalFile) current ).getNativeFile().toPath();
            this.allocation = null;
            if ( Files.isSymbolicLink( this.nativeTarget ) ) {
                throw new IOException( "Cannot publish over a link." );
            }
        }
        else {
            if ( current != null && !( current instanceof FileNode ) ) {
                throw new IOException( "Target is not a regular file." );
            }
            volumes.loadVolume( bucket.getVolumeGuid() );
            this.nativeTarget = null;
            // The linear allocator obtains the last allocated offset per channel.
            this.allocation = VOLUMES.computeIfAbsent( bucket.getVolumeGuid(), id -> new ReentrantLock( true ) );

        }
    }

    // Namespace for an explicit empty-directory entry. This is never a user data file.
    public static final String DIRECTORY_ENTRY = ".uofs-directory-v1";

    public static boolean reserved( String name ) {
        if ( DIRECTORY_ENTRY.equalsIgnoreCase( name ) ) {
            return true;
        }
        if ( name.regionMatches( true, 0, ".uofs-mpu-", 0, 10 ) && name.length() == 46 ) {
            return name.substring( 10 ).matches( "[0-9a-fA-F-]{36}" );
        }
        return name.startsWith( PREFIX ) && name.length() == PREFIX.length() + 36
                && name.substring( PREFIX.length() ).matches( "[0-9a-fA-F-]{36}" );
    }

    public static boolean hidden( File file ) {
        if ( !reserved( file.getName() ) ) {
            return false;
        }
        return Files.isRegularFile( file.toPath(), LinkOption.NOFOLLOW_LINKS )
                && ( !DIRECTORY_ENTRY.equalsIgnoreCase( file.getName() ) || file.length() == 0 );
    }

    public static boolean directoryEntry( ElementNode node ) {
        if ( node instanceof FileNode ) {
            return ( (FileNode) node ).getDefinitionSize() == 0;
        }
        if ( node instanceof ExternalFile ) {
            File file = ( (ExternalFile) node ).getNativeFile();
            return hidden( file ) && DIRECTORY_ENTRY.equalsIgnoreCase( file.getName() );
        }
        return false;
    }

    private static UserDefinedFileAttributeView attributes( Path file ) {
        return Files.getFileAttributeView( file, UserDefinedFileAttributeView.class, LinkOption.NOFOLLOW_LINKS );
    }

    private static void mark( Path file, boolean owned ) {
        try {
            UserDefinedFileAttributeView view = attributes( file );
            if ( view != null ) {
                if ( owned ) {
                    view.write( OWNER, StandardCharsets.US_ASCII.encode( file.getFileName().toString() ) );
                }
                else if ( view.list().contains( OWNER ) ) {
                    view.delete( OWNER );
                }
            }
        }
        catch ( IOException | UnsupportedOperationException ex ) {
            // Mounts without extended attributes require manual reconciliation after a crash.
            LOG.log( Level.FINE, "Staging ownership attributes unavailable.", ex );
        }
    }

    private static boolean owned( Path file ) throws IOException {
        UserDefinedFileAttributeView view = attributes( file );
        if ( view == null || !view.list().contains( OWNER ) || view.size( OWNER ) != file.getFileName().toString().length() ) {
            return false;
        }
        ByteBuffer buffer = ByteBuffer.allocate( 64 );
        view.read( OWNER, buffer );
        return file.getFileName().toString().equals( StandardCharsets.US_ASCII.decode( buffer.flip() ).toString() );
    }

    // Only collect our own reserved UUID-v4 staging files. Never traverse subdirectories.
    private static void collectAbandoned( Path parent ) throws IOException {
        try ( DirectoryStream<Path> paths = Files.newDirectoryStream( parent, PREFIX + "*" ) ) {
            long cutoff = System.currentTimeMillis() - 86400000L;
            for ( Path path : paths ) {
                String name = path.getFileName().toString();
                if ( !reserved( name ) || ACTIVE.contains( path )
                        || !name.substring( PREFIX.length() ).matches( "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}" ) ) {
                    continue;
                }
                try {
                    BasicFileAttributes attrs = Files.readAttributes( path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS );
                    if ( attrs.isRegularFile() && attrs.lastModifiedTime().toMillis() < cutoff && owned( path ) ) {
                        Files.deleteIfExists( path );
                    }
                }
                catch ( IOException ex ) {
                    LOG.log( Level.FINE, "Deferred staging cleanup.", ex );
                }
            }
        }
    }

    public static void deleteRegular( ExternalFile file ) throws IOException {
        unlinkRegular( file );
    }

    public static boolean unlinkRegular( ExternalFile file ) throws IOException {
        Path target = file.getNativeFile().toPath();
        try ( var ignored = ArchNativeExternalFileObject.changing( file ) ) {
            return Files.isRegularFile( target, LinkOption.NOFOLLOW_LINKS ) && Files.deleteIfExists( target );
        }
    }

    public static boolean unlinkRegular( ExternalFile file, String expected ) throws IOException {
        if ( expected.startsWith( "ntfs:" ) ) {
            try ( var ignored = ArchNativeExternalFileObject.changing( file ) ) {
                return WindowsDirectory.unlinkFile( file.getNativeFile().toPath(), expected.substring( 5 ) );
            }
        }
        return !NativeFileIdentity.isWeak( expected ) && expected.equals( nativeStamp( file ) ) && unlinkRegular( file );
    }

    public static String nativeStamp( ExternalFile file ) throws IOException {
        return NativeFileIdentity.contentStamp( file.getNativeFile().toPath() );
    }

    public UFileChannel openNativeStage() throws IOException {
        if ( this.nativeTarget == null ) {
            return null;
        }
        try {
            return this.open();
        }
        catch ( IOException | RuntimeException failure ) {
            this.close();
            throw failure;
        }
    }

    public UFileChannel open() throws IOException {
        if ( this.temporary != null || this.detached != null ) {
            throw new IllegalStateException( "Staging channel already opened." );
        }
        if ( this.nativeTarget != null ) {
            Path directory = this.nativeTarget.getParent();
            collectAbandoned( directory );
            Path stage = directory.resolve( PREFIX + UUID.randomUUID() );
            UFileChannel channel = new NativeExternalFileChannel( new GenericNativeExternalFile( stage.toFile() ), UFileOpenOption.CREATE );
            this.temporary = stage;
            ACTIVE.add( this.temporary );
            try {
                this.mszTemporaryKey = NativeFileIdentity.physicalKey( this.temporary, false );
                mark( this.temporary, true );
            }
            catch ( IOException | RuntimeException failure ) {
                channel.close();
                throw failure;
            }
            return channel;
        }
        this.allocation.lock();
        GenericFileNode node = new GenericFileNode( this.fs );
        node.setName( PREFIX + node.getGuid() );
        node.setBucketGuid( this.bucket.getGuid() );
        node.setUpdateTime( LocalDateTime.now() );
        this.fs.getFileMasterManipulator().compositionTransaction( tx -> {
            String state = tx.first( "SELECT bucket_status FROM hydra_uofs_bucket WHERE guid=? AND volume_guid=? FOR UPDATE",
                    row -> row.getString( 1 ), this.bucket.getGuid(), this.bucket.getVolumeGuid() );
            if ( !"READY".equals( state ) ) {
                throw new IllegalStateException( "Publication bucket changed." );
            }
            FileManipulator mapper = tx.files;
            mapper.insertDetachedNode( node.getGuid(), this.bucket.getGuid(),
                    UOIUtils.createLocalJavaClass( GenericFileNode.class.getName() ).toString() );
            mapper.insert( node );
            FileReclaimer.stage( tx, node.getGuid(), this.bucket.getGuid(), this.fs.getConfig().getReclaimPolicy() );
            return null;
        } );
        this.detached = node;
        FileReclaimer.pin( node.getGuid() );
        return this.fs.open( this.detached, UFileOpenOption.CREATE, this.volumes );
    }

    /** Inspect the committed staging bytes before an existing target is replaced. */
    public UFileChannel openStagedRead() throws IOException {
        if ( this.published || this.temporary == null && this.detached == null ) {
            throw new IllegalStateException( "No staged file available." );
        }
        if ( this.temporary == null ) {
            return this.fs.open( this.detached, UFileOpenOption.READ, this.volumes );
        }
        return new NativeExternalFileChannel( new GenericNativeExternalFile( this.temporary.toFile() ), UFileOpenOption.READ );
    }

    /** The caller serializes validation and the switch against other namespace mutations. */
    public void publish( ElementNode previous ) throws IOException {
        try ( var ignored = this.fs.mutations().beforeMutation( previous ) ) {
            this.publishCurrent( previous );
        }
    }

    private void publishCurrent( ElementNode previous ) throws IOException {
        if ( this.published ) {
            throw new IllegalStateException( "Already published." );
        }
        if ( this.nativeTarget != null ) {
            if ( !( previous instanceof ExternalFile )
                    || !this.nativeTarget.equals( ( (ExternalFile) previous ).getNativeFile().toPath() )
                    || Files.isSymbolicLink( this.nativeTarget ) ) {
                throw new IOException( "External target changed." );
            }
            if ( this.mszTemporaryKey != null && !this.mszTemporaryKey.equals( NativeFileIdentity.physicalKey( this.temporary, false ) ) ) {
                throw new IOException( "Private publication file changed." );
            }
            mark( this.temporary, false );
            if ( !( (ExternalFile) previous ).exists() ) {
                // An atomic link fails if another writer has already created the destination.
                Files.createLink( this.nativeTarget, this.temporary );
            }
            else {
                Files.move( this.temporary, this.nativeTarget, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING );
            }
            this.published = true;
            return;
        }

        String treePath;
        if ( this.path.startsWith( "/" ) ) {
            treePath = this.path.substring( 1 );
        }
        else {
            treePath = this.path;
        }
        int slash = treePath.lastIndexOf( '/' );
        String name = treePath.substring( slash + 1 );
        ElementNode parent = this.fs.queryElement( treePath.substring( 0, slash ) );
        if ( parent == null || parent.evinceFolder() == null || !Objects.equals( parent.getBucketGuid(), this.bucket.getGuid() ) ) {
            throw new IOException( "Invalid publication parent." );
        }
        this.volumes.loadVolume( this.bucket.getVolumeGuid() );
        GUID id = this.detached.getGuid();
        FileNode old;
        if ( previous instanceof FileNode ) {
            old = (FileNode) previous;
        }
        else {
            old = null;
        }
        int count;
        if ( previous == null ) {
            count = this.fs.getFileMasterManipulator().compositionTransaction( tx -> {
                FileManipulator mapper = tx.files;
                if ( mapper.lockParent( parent.getGuid() ) == null ) {
                    return 0;
                }
                int inserted = mapper.publishNewFile( id, parent.getGuid(), this.bucket.getGuid(), name );
                if ( inserted == 1 ) {
                    mapper.rename( id, name );
                    FileReclaimer.publishStage( tx, id, this.bucket.getGuid() );
                }
                return inserted;
            } );
        }
        else if ( old != null ) {
            this.fs.invalidateFilePath( treePath, old.getGuid() );
            count = this.fs.getFileMasterManipulator().compositionTransaction( tx -> {
                int replaced = FileReclaimer.replaceAndRetire( tx, id, parent.getGuid(), this.bucket.getGuid(),
                        name, old, id, "REPLACED" );
                if ( replaced > 0 ) {
                    FileReclaimer.publishStage( tx, id, this.bucket.getGuid() );
                }
                return replaced;
            } );
        }
        else {
            throw new IOException( "Target type changed." );
        }
        if ( count == 0 ) {
            throw new java.nio.file.FileAlreadyExistsException( "Target changed during publication." );
        }
        this.published = true;
        if ( old != null ) {
            this.fs.invalidateFilePath( treePath, old.getGuid() );
            new FileReclaimer( this.fs, this.volumes ).reclaim( old.getGuid(), false );
        }
    }

    @Override
    public void close() throws IOException {
        try {
            if ( this.temporary != null ) {
                ACTIVE.remove( this.temporary );
                try {
                    if ( this.mszTemporaryKey == null ) {
                        Files.deleteIfExists( this.temporary );
                    }
                    else if ( !Files.notExists( this.temporary, LinkOption.NOFOLLOW_LINKS ) ) {
                        if ( WindowsDirectory.supports( this.temporary ) ) {
                            if ( !WindowsDirectory.unlinkPhysical( this.temporary, this.mszTemporaryKey ) ) {
                                LOG.fine( "Private publication file removal not confirmed." );
                            }
                        }
                        else if ( this.mszTemporaryKey.equals( NativeFileIdentity.physicalKey( this.temporary, false ) ) ) {
                            Files.delete( this.temporary );
                        }
                    }
                }
                catch ( IOException ex ) {
                    LOG.log( Level.WARNING, "Deferred native staging cleanup.", ex );
                }
            }
            if ( this.detached != null ) {
                GUID id = this.detached.getGuid();
                this.detached = null;
                FileReclaimer.unpin( id );
                if ( !this.published ) {
                    new FileReclaimer( this.fs, this.volumes ).reclaim( id, true );
                }
            }
        }
        finally {
            if ( this.allocation != null && this.allocation.isHeldByCurrentThread() ) {
                this.allocation.unlock();
            }
        }
    }
}
