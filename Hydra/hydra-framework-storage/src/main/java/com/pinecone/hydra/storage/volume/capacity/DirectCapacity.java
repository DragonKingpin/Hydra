package com.pinecone.hydra.storage.volume.capacity;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.StorageRoot;
import com.pinecone.hydra.storage.file.fat.entity.FileChunkLocation;
import com.pinecone.hydra.storage.file.source.FileMasterManipulator;
import com.pinecone.hydra.storage.transaction.StorageTransactionScope;
import com.pinecone.hydra.storage.transaction.projection.ReservationCursor;
import com.pinecone.hydra.storage.transaction.projection.ReservationOwner;
import com.pinecone.hydra.storage.transaction.projection.VolumeUsage;
import com.pinecone.hydra.storage.volume.VolumeCapacityException;
import com.pinecone.hydra.storage.volume.VolumeManager;
import com.pinecone.hydra.storage.volume.core.ArchVolume;
import com.pinecone.hydra.storage.volume.core.Volume;
import com.pinecone.hydra.storage.volume.core.VolumeAllocationMode;
import com.pinecone.hydra.storage.volume.object.ObjectVolume;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/** Simple direct volumes. Serialize admission on the volume row, never the payload write. */
public final class DirectCapacity {
    private static final Logger LOG = Logger.getLogger( DirectCapacity.class.getName() );
    private final FileMasterManipulator mStore;
    private final VolumeManager mVolumes;
    private final Set<GUID> mActive = ConcurrentHashMap.newKeySet();

    public DirectCapacity( FileMasterManipulator store, VolumeManager volumes ) {
        this.mStore = store;
        this.mVolumes = volumes;
    }

    private static VolumeUsage lock( StorageTransactionScope tx, GUID volume ) {
        VolumeUsage usage = tx.capacity().lockUsage( volume );
        if ( usage == null ) {
            throw new IllegalStateException( "Missing simple direct volume." );
        }
        return usage;
    }

    public void reserve( FileChunkLocation location, GUID file ) throws IOException {
        GUID volume = location.getVolumeGuid();
        this.mVolumes.loadVolume( volume );
        long bytes = location.getLengthBytes();
        GUID id = location.getGuid();
        if ( !this.mActive.add( id ) ) {
            throw new IllegalStateException( "Duplicate volume reservation." );
        }
        try {
            boolean admitted = this.mStore.storageTransaction( tx -> {
                VolumeUsage usage = lock( tx, volume );
                long reserved = tx.capacity().reservedBytes( volume );
                if ( bytes < 0 || usage.mnCommitted > usage.mnSize || reserved > usage.mnSize - usage.mnCommitted
                        || bytes > usage.mnSize - usage.mnCommitted - reserved ) {
                    return false;
                }
                if ( tx.capacity().occupied( file, location.getObjectKey(), volume ) != null ) {
                    throw new IllegalStateException( "Object key already allocated." );
                }
                tx.requireOne(
                        tx.capacity().reserve( id, volume, file, location.getChunkGuid(), location.getObjectKey(), bytes ) );
                return true;
            } );
            if ( !admitted ) {
                throw new VolumeCapacityException();
            }
        }
        catch ( IOException | RuntimeException failure ) {
            this.mActive.remove( id );
            throw failure;
        }
    }

    private static void account( StorageTransactionScope tx, GUID volume, long bytes ) {
        if ( bytes < 0 ) {
            throw new IllegalStateException( "Invalid direct volume accounting." );
        }
        tx.capacity().recordGrowth( UUID.randomUUID().toString(), bytes, volume );
        tx.requireOne( tx.capacity().commitUsage( bytes, volume ) );
        tx.requireOne( tx.capacity().commitPhysicalUsage( bytes, volume ) );
    }

    private void refreshCachedUsage( GUID volume ) throws IOException {
        Volume cached = this.mVolumes.loadVolume( volume );
        if ( cached instanceof ArchVolume ) {
            synchronized ( cached ) {
                long bytes = this.mStore.storageTransaction( tx -> tx.capacity().committedBytes( volume ) );
                ArchVolume current = (ArchVolume) cached;
                current.setCommittedBytes( bytes );
                if ( bytes >= current.getLogicalSize() ) {
                    current.setAllocationMode( VolumeAllocationMode.THICK );
                }
            }
        }
    }

    public void finish( FileChunkLocation location ) throws IOException {
        try {
            this.settle( location.getGuid(), location.getVolumeGuid() );
        }
        finally {
            this.mActive.remove( location.getGuid() );
        }
    }

    private static final class Settlement {
        static final Settlement SETTLED = new Settlement( null );
        static final Settlement REVIEW = new Settlement( null );
        private final String mObjectKey;

        Settlement( String key ) {
            this.mObjectKey = key;
        }
    }

    // Only a matching persisted FAT location can turn a reservation into committed usage.
    private void settle( GUID id, GUID volume ) throws IOException {
        this.mVolumes.loadVolume( volume );
        Settlement result = this.mStore.storageTransaction( tx -> {
            VolumeUsage usage = lock( tx, volume );
            ReservationOwner owner = tx.capacity().lockOwner( id, volume );
            if ( owner == null ) {
                return Settlement.SETTLED;
            }
            String key = owner.mszKey;
            Long length = tx.capacity().publishedLength( id );
            if ( length != null && this.isPrivateObject( key, owner.mszFile )
                    && length >= 0 && length <= usage.mnSize - usage.mnCommitted ) {
                account( tx, volume, Math.addExact( usage.mnCommitted, length ) );
                tx.requireOne( tx.capacity().consume( id ) );
                return Settlement.SETTLED;
            }
            if ( !this.isPrivateObject( key, owner.mszFile )
                    || tx.capacity().locationExists( volume, key, id ) != null ) {
                tx.requireOne( tx.capacity().review( id ) );
                return Settlement.REVIEW;
            }
            return new Settlement( key );
        } );
        if ( result == Settlement.REVIEW ) {
            throw new IOException( "Direct volume reservation requires review: " + id );
        }
        if ( result != Settlement.SETTLED ) {
            String abandoned = result.mObjectKey;
            // The reservation still excludes a new writer for this key during physical cleanup.
            this.deleteConfirmed( volume, abandoned );
            this.mStore.storageTransaction( tx -> {
                tx.requireOne( tx.capacity().discard( id, volume, abandoned ) );
                return null;
            } );
        }
        this.refreshCachedUsage( volume );
    }

    private boolean isPrivateObject( String key, String file ) {
        var config = this.mVolumes.getConfig();
        Path relative = Paths.get( key );
        Path directory = Paths.get( config.getTitanHomeDirectory(), config.getObjectDataDirectory(), file );
        return !relative.isAbsolute() && !relative.startsWith( ".." ) && relative.normalize().equals( relative )
                && directory.equals( relative.getParent() )
                && relative.getFileName().toString().matches( Pattern.quote( config.getChunkFilePrefix() )
                        + "[0-9]{12,}" + Pattern.quote( config.getChunkFileExtension() ) );
    }

    private void deleteConfirmed( GUID volume, String key ) throws IOException {
        Volume target = this.mVolumes.loadVolume( volume );
        Path root = StorageRoot.requireAbsolute( target.getObjectRoot(), "physical.rootPath [" + volume + "]" ).normalize();
        Path object = root.resolve( key ).normalize();
        if ( !object.startsWith( root ) || root.equals( object ) || !Files.isDirectory( root ) ) {
            throw new IOException( "Direct volume root unavailable." );
        }
        ( (ObjectVolume) target ).deleteObject( key );
        this.mVolumes.loadVolume( volume );
        if ( !Files.notExists( object, LinkOption.NOFOLLOW_LINKS ) || !Files.isDirectory( root ) ) {
            throw new IOException( "Physical release could not be confirmed." );
        }
    }

    public void release( FileChunkLocation location ) throws IOException {
        this.release( location, null );
    }

    /** Boot rollback must record the receipt in the very transaction which returns capacity. */
    public void release( FileChunkLocation location, GUID journal ) throws IOException {
        GUID volume = location.getVolumeGuid();
        GUID id = location.getGuid();
        String file = this.mStore.storageTransaction( tx -> tx.capacity().owner(
                        id, volume, location.getObjectKey(), location.getChunkGuid(),
                        location.getLengthBytes() ) );
        if ( file == null || !this.isPrivateObject( location.getObjectKey(), file ) ) {
            throw new IOException( "Direct object release identity mismatch." );
        }
        this.deleteConfirmed( volume, location.getObjectKey() );
        this.mStore.storageTransaction( tx -> {
            VolumeUsage usage = lock( tx, volume );
            int removed = tx.capacity().unlink(
                    id, volume, location.getChunkGuid(), location.getObjectKey(),
                    location.getLengthBytes() );
            if ( removed != 1 ) {
                throw new IllegalStateException( "Location changed during release." );
            }
            if ( journal != null ) {
                tx.requireOne( tx.capacity().rollbackItem( journal, id ) );
            }
            if ( tx.capacity().cancel(
                    id, volume, file, location.getChunkGuid(), location.getObjectKey(),
                    location.getLengthBytes() ) == 0 ) {
                if ( tx.capacity().exists( id ) != null ) {
                    throw new IllegalStateException( "Unresolved capacity reservation." );
                }
                account( tx, volume, usage.mnCommitted - location.getLengthBytes() );
            }
            return null;
        } );
        this.refreshCachedUsage( volume );
    }

    /** Explicit maintenance only. Do not overwrite a concurrent admission with an old disk scan. */
    public void reconcile( GUID volume, long measured ) throws IOException {
        this.mStore.storageTransaction( tx -> {
            lock( tx, volume );
            Long live = tx.capacity().publishedBytes( volume );
            if ( measured != live || tx.capacity().pending( volume ) != null ) {
                throw new IllegalStateException( "Cannot reconcile a busy or inconsistent direct volume." );
            }
            account( tx, volume, measured );
            return null;
        } );
        this.refreshCachedUsage( volume );
    }

    /** Called only before admitting writers. The normal daemon keeps its age and active-write guards. */
    public void recoverOnStartup() throws IOException {
        long cursor = 0;
        while ( true ) {
            long after = cursor;
            var batch = this.mStore.storageTransaction( tx -> tx.capacity().page( after ) );
            if ( batch.isEmpty() ) {
                return;
            }
            for ( ReservationCursor row : batch ) {
                this.settle( row.mGuid, row.mVolume );
                cursor = row.mnId;
            }
        }
    }

    public void recover() throws IOException {
        int seconds = this.mVolumes.getConfig().getReservationExpirySeconds();
        var expired = this.mStore.storageTransaction( tx -> tx.capacity().expired( seconds ) );
        for ( ReservationCursor item : expired ) {
            if ( this.mActive.add( item.mGuid ) ) {
                try {
                    this.settle( item.mGuid, item.mVolume );
                }
                catch ( IOException | RuntimeException failure ) {
                    LOG.log( Level.WARNING, "Deferred direct reservation: " + item.mGuid, failure );
                    this.mStore.storageTransaction( tx -> tx.capacity().touch( item.mGuid ) );
                }
                finally {
                    this.mActive.remove( item.mGuid );
                }
            }
        }
    }
}
