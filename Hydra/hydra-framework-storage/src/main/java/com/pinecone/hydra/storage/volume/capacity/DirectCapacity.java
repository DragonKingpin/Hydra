package com.pinecone.hydra.storage.volume.capacity;

import com.pinecone.hydra.storage.StorageRoot;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.fat.entity.FileChunkLocation;
import com.pinecone.hydra.storage.file.source.CompositionScope;
import com.pinecone.hydra.storage.file.source.FileMasterManipulator;
import com.pinecone.hydra.storage.volume.VolumeCapacityException;
import com.pinecone.hydra.storage.volume.VolumeManager;
import com.pinecone.hydra.storage.volume.core.ArchVolume;
import com.pinecone.hydra.storage.volume.core.Volume;
import com.pinecone.hydra.storage.volume.core.VolumeAllocationMode;
import com.pinecone.hydra.storage.volume.object.ObjectVolume;
import com.pinecone.ulf.util.guid.GUIDs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Simple direct volumes. Serialize admission on the volume row, never the payload write. */
public final class DirectCapacity {
    private static final Logger LOG = Logger.getLogger( DirectCapacity.class.getName() );
    private static final String TABLE = "hydra_volume_capacity_reservation";
    private static final String LOCATIONS = "hydra_uofs_fat_chunk_location";
    private final FileMasterManipulator mStore;
    private final VolumeManager mVolumes;
    private final Set<GUID> mActive = ConcurrentHashMap.newKeySet();

    public DirectCapacity( FileMasterManipulator store, VolumeManager volumes ) {
        this.mStore = store;
        this.mVolumes = volumes;
    }

    private static long[] lock( CompositionScope tx, GUID volume ) {
        long[] usage = tx.first( "SELECT logical_size,committed_bytes FROM hydra_volume "
                + "WHERE guid=? AND mapping_mode='VOLUME_DIRECT_OBJECT' AND volume_type='SIMPLE' FOR UPDATE",
                row -> new long[]{ row.getLong( 1 ), row.getLong( 2 ) }, volume );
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
            boolean admitted = this.mStore.compositionTransaction( tx -> {
                long[] usage = lock( tx, volume );
                long reserved = tx.first( "SELECT COALESCE(SUM(length_bytes),0) FROM " + TABLE
                        + " WHERE volume_guid=?", row -> row.getLong( 1 ), volume );
                if ( bytes < 0 || usage[1] > usage[0] || reserved > usage[0] - usage[1]
                        || bytes > usage[0] - usage[1] - reserved ) {
                    return false;
                }
                if ( tx.first( "SELECT 1 FROM " + TABLE + " WHERE file_guid=? AND BINARY object_key=? "
                        + "UNION ALL SELECT 1 FROM " + LOCATIONS + " WHERE object_key=? AND volume_guid=? LIMIT 1",
                        row -> 1, file, location.getObjectKey(), location.getObjectKey(), volume ) != null ) {
                    throw new IllegalStateException( "Object key already allocated." );
                }
                tx.requireOne( "INSERT INTO " + TABLE + " (guid,volume_guid,file_guid,chunk_guid,object_key,length_bytes) "
                        + "VALUES (?,?,?,?,?,?)", id, volume, file, location.getChunkGuid(), location.getObjectKey(), bytes );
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

    private static void account( CompositionScope tx, GUID volume, long bytes ) {
        if ( bytes < 0 ) {
            throw new IllegalStateException( "Invalid direct volume accounting." );
        }
        tx.update( "INSERT INTO hydra_volume_event (guid,volume_guid,event_type,event_status,event_payload) "
                + "SELECT ?,guid,'VOLUME_ALLOCATION_PROMOTED','SUCCESS',JSON_OBJECT('fromMode','THIN',"
                + "'toMode','THICK','committedBytes',?,'logicalSize',logical_size,'reason','COMMITTED_REACHED_LOGICAL_SIZE') "
                + "FROM hydra_volume WHERE guid=? AND allocation_mode='THIN' AND logical_size<=?",
                UUID.randomUUID().toString(), bytes, volume, bytes );
        tx.requireOne( "UPDATE hydra_volume SET committed_bytes=?,"
                + "allocation_mode=IF(allocation_mode='THIN' AND logical_size<=?,'THICK',allocation_mode) "
                + "WHERE guid=?", bytes, bytes, volume );
        tx.requireOne( "UPDATE hydra_volume_physical physical JOIN hydra_volume_extent extent "
                + "ON extent.physical_guid=physical.guid SET physical.committed_bytes=? WHERE extent.parent_guid=?",
                bytes, volume );
    }

    private void refreshCachedUsage( GUID volume ) throws IOException {
        Volume cached = this.mVolumes.loadVolume( volume );
        if ( cached instanceof ArchVolume ) {
            synchronized ( cached ) {
                long bytes = this.mStore.compositionTransaction( tx -> tx.first(
                        "SELECT committed_bytes FROM hydra_volume WHERE guid=?", row -> row.getLong( 1 ), volume ) );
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
        Settlement result = this.mStore.compositionTransaction( tx -> {
            long[] usage = lock( tx, volume );
            String[] owner = tx.first( "SELECT object_key,file_guid FROM " + TABLE + " WHERE guid=? AND volume_guid=? "
                    + "AND status='RESERVED' FOR UPDATE", row -> new String[]{ row.getString( 1 ), row.getString( 2 ) },
                    id, volume );
            if ( owner == null ) {
                return Settlement.SETTLED;
            }
            String key = owner[0];
            Long length = tx.first( "SELECT charge.length_bytes FROM " + TABLE + " charge JOIN "
                    + LOCATIONS + " location ON location.guid=charge.guid AND location.chunk_guid=charge.chunk_guid "
                    + "AND location.volume_guid=charge.volume_guid AND BINARY location.object_key=charge.object_key "
                    + "AND location.location_type='VOLUME_DIRECT_OBJECT' AND location.object_offset=0 "
                    + "AND location.length_bytes=charge.length_bytes JOIN hydra_uofs_fat_chunk chunk "
                    + "ON chunk.guid=location.chunk_guid AND chunk.file_guid=charge.file_guid "
                    + "AND chunk.bucket_guid=location.bucket_guid WHERE charge.guid=?", row -> row.getLong( 1 ), id );
            if ( length != null && this.isPrivateObject( key, owner[1] )
                    && length >= 0 && length <= usage[0] - usage[1] ) {
                account( tx, volume, Math.addExact( usage[1], length ) );
                tx.requireOne( "DELETE FROM " + TABLE + " WHERE guid=?", id );
                return Settlement.SETTLED;
            }
            if ( !this.isPrivateObject( key, owner[1] ) || tx.first(
                    "SELECT 1 FROM " + LOCATIONS + " WHERE volume_guid=? AND object_key=? "
                    + "UNION ALL SELECT 1 FROM " + LOCATIONS + " WHERE guid=? LIMIT 1",
                    row -> 1, volume, key, id ) != null ) {
                tx.requireOne( "UPDATE " + TABLE + " SET status='REVIEW' WHERE guid=?", id );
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
            this.mStore.compositionTransaction( tx -> {
                tx.requireOne( "DELETE FROM " + TABLE + " WHERE guid=? AND volume_guid=? AND BINARY object_key=? "
                        + "AND status='RESERVED'", id, volume, abandoned );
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
        String file = this.mStore.compositionTransaction( tx -> tx.first(
                "SELECT c.file_guid FROM " + LOCATIONS + " l JOIN hydra_uofs_fat_chunk c ON c.guid=l.chunk_guid "
                + "AND c.bucket_guid=l.bucket_guid JOIN hydra_volume v ON v.guid=l.volume_guid "
                + "LEFT JOIN " + TABLE + " r ON r.guid=l.guid "
                + "WHERE ((r.guid IS NULL AND v.committed_bytes>=l.length_bytes) OR (r.status='RESERVED' "
                + "AND r.file_guid=c.file_guid AND r.volume_guid=l.volume_guid AND r.chunk_guid=l.chunk_guid "
                + "AND BINARY r.object_key=l.object_key AND r.length_bytes=l.length_bytes)) "
                + "AND l.guid=? AND l.volume_guid=? AND BINARY l.object_key=? "
                + "AND l.chunk_guid=? AND l.length_bytes=? AND l.location_type='VOLUME_DIRECT_OBJECT' "
                + "AND NOT EXISTS (SELECT 1 FROM " + LOCATIONS + " other WHERE other.volume_guid=l.volume_guid "
                + "AND other.object_key=l.object_key AND other.guid<>l.guid)",
                row -> row.getString( 1 ), id, volume, location.getObjectKey(), location.getChunkGuid(), location.getLengthBytes() ) );
        if ( file == null || !this.isPrivateObject( location.getObjectKey(), file ) ) {
            throw new IOException( "Direct object release identity mismatch." );
        }
        this.deleteConfirmed( volume, location.getObjectKey() );
        this.mStore.compositionTransaction( tx -> {
            long[] usage = lock( tx, volume );
            int removed = tx.update( "DELETE FROM " + LOCATIONS + " WHERE guid=? AND volume_guid=? AND chunk_guid=? "
                    + "AND BINARY object_key=? AND length_bytes=?", id, volume, location.getChunkGuid(),
                    location.getObjectKey(), location.getLengthBytes() );
            if ( removed != 1 ) {
                throw new IllegalStateException( "Location changed during release." );
            }
            if ( journal != null ) {
                tx.requireOne( "UPDATE hydra_uofs_journal_item SET item_status='ROLLED_BACK' WHERE journal_guid=? "
                        + "AND location_guid=? AND item_type='OBJECT' AND item_status='APPLIED'", journal, id );
            }
            if ( tx.update( "DELETE FROM " + TABLE + " WHERE guid=? AND volume_guid=? AND status='RESERVED' "
                    + "AND file_guid=? AND chunk_guid=? AND BINARY object_key=? AND length_bytes=?",
                    id, volume, file, location.getChunkGuid(), location.getObjectKey(), location.getLengthBytes() ) == 0 ) {
                if ( tx.first( "SELECT 1 FROM " + TABLE + " WHERE guid=?", r -> 1, id ) != null ) {
                    throw new IllegalStateException( "Unresolved capacity reservation." );
                }
                account( tx, volume, usage[1] - location.getLengthBytes() );
            }
            return null;
        } );
        this.refreshCachedUsage( volume );
    }

    /** Explicit maintenance only. Do not overwrite a concurrent admission with an old disk scan. */
    public void reconcile( GUID volume, long measured ) throws IOException {
        this.mStore.compositionTransaction( tx -> {
            lock( tx, volume );
            Long live = tx.first( "SELECT COALESCE(SUM(length_bytes),0) FROM " + LOCATIONS
                    + " WHERE volume_guid=?", row -> row.getLong( 1 ), volume );
            if ( measured != live || tx.first( "SELECT 1 FROM " + TABLE + " WHERE volume_guid=? LIMIT 1",
                    row -> 1, volume ) != null ) {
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
            var batch = this.mStore.compositionTransaction( tx -> tx.list(
                    "SELECT id,guid,volume_guid FROM " + TABLE + " WHERE status='RESERVED' AND id>? ORDER BY id LIMIT 64",
                    r -> new String[]{ r.getString( 1 ), r.getString( 2 ), r.getString( 3 ) }, after ) );
            if ( batch.isEmpty() ) {
                return;
            }
            for ( String[] row : batch ) {
                this.settle( GUIDs.GUID128( row[1] ), GUIDs.GUID128( row[2] ) );
                cursor = Long.parseLong( row[0] );
            }
        }
    }

    public void recover() throws IOException {
        for ( GUID[] item : this.mStore.compositionTransaction( tx -> tx.list(
                "SELECT guid,volume_guid FROM " + TABLE + " WHERE status='RESERVED' "
                + "AND update_time<DATE_SUB(NOW(),INTERVAL ? SECOND) ORDER BY update_time,id LIMIT 64",
                row -> new GUID[]{ GUIDs.GUID128( row.getString( 1 ) ), GUIDs.GUID128( row.getString( 2 ) ) },
                this.mVolumes.getConfig().getReservationExpirySeconds() ) ) ) {
            if ( this.mActive.add( item[0] ) ) {
                try {
                    this.settle( item[0], item[1] );
                }
                catch ( IOException | RuntimeException failure ) {
                    LOG.log( Level.WARNING, "Deferred direct reservation: " + item[0], failure );
                    this.mStore.compositionTransaction( tx -> tx.update(
                            "UPDATE " + TABLE + " SET update_time=NOW() WHERE guid=?", item[0] ) );
                }
                finally {
                    this.mActive.remove( item[0] );
                }
            }
        }
    }
}
