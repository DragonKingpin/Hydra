package com.pinecone.hydra.storage.file.reclaim;

import com.pinecone.hydra.storage.volume.medium.MediumUnavailableException;
import java.util.List;

import com.pinecone.hydra.storage.file.ReclaimPolicy;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.journal.recovery.JournalHandoff;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.file.UofsPublication;
import com.pinecone.hydra.storage.file.entity.FileNode;
import com.pinecone.hydra.storage.file.source.CompositionScope;
import com.pinecone.hydra.storage.file.source.FileMasterManipulator;
import com.pinecone.hydra.storage.volume.VolumeManager;
import com.pinecone.ulf.util.guid.GUIDs;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/** The namespace switch and its detached file owner must commit together. */
public final class FileReclaimer {
    private static final Logger LOG = Logger.getLogger( FileReclaimer.class.getName() );
    private static final String TABLE = "hydra_uofs_file_reclaim_intent";
    private static final String DUE = "((status='PENDING' AND next_retry_time<=NOW()) "
            + "OR (status='RECLAIMING' AND lease_until<=NOW()))";
    private static final Map<GUID, Integer> PINS = new HashMap<>();
    private final KOMFileSystem mFs;
    private final VolumeManager mVolumes;
    private final FileMasterManipulator mStore;

    private final ReclaimPolicy mPolicy;
    private long mnAfter;
    private long mnThrough;

    public FileReclaimer( KOMFileSystem fs, VolumeManager volumes ) {
        this.mPolicy = fs.getConfig().getReclaimPolicy();
        this.mFs = fs;
        this.mVolumes = volumes;
        this.mStore = fs.getFileMasterManipulator();
    }

    // A channel may be closed by another thread. No thread-affine lock spans user I/O.
    public static synchronized void pin( GUID id ) {
        if ( PINS.getOrDefault( id, 0 ) < 0 ) {
            throw new IllegalStateException( "File is being reclaimed." );
        }
        PINS.merge( id, 1, Integer::sum );
    }

    public static synchronized void unpin( GUID id ) {
        PINS.computeIfPresent( id, ( key, count ) -> {
            if ( count > 1 ) {
                return count - 1;
            }
            return null;
        } );
    }

    private static synchronized boolean begin( GUID id ) {
        return PINS.putIfAbsent( id, -1 ) == null;
    }

    public static void stage( CompositionScope tx, GUID id, GUID bucket, ReclaimPolicy policy ) {
        tx.requireOne( "INSERT INTO " + TABLE + " (guid,bucket_guid,file_guid,operation_guid,reason,next_retry_time) "
                + "VALUES (?,?,?,?,'STAGING',DATE_ADD(NOW(),INTERVAL ? HOUR))", UUID.randomUUID().toString(), bucket, id, id, policy.mnStagingHours );
    }

    public static void publishStage( CompositionScope tx, GUID id, GUID bucket ) {
        tx.requireOne( "DELETE FROM " + TABLE + " WHERE file_guid=? AND bucket_guid=? AND reason='STAGING' "
                + "AND status='PENDING'", id, bucket );
    }

    public static int replaceAndRetire( CompositionScope tx, GUID id, GUID parent, GUID bucket, String name,
                                        FileNode old, GUID operation, String reason ) {
        int count = tx.files.replaceFile( id, parent, bucket, name, old.getGuid(),
                old.getDefinitionSize(), old.getChecksum(), old.getCrc32Xor() );
        // A multi-table UPDATE affects the edge, the previous file and the candidate.
        if ( count > 0 ) {
            if ( !tx.files.isDetached( old.getGuid(), bucket ) ) {
                throw new IllegalStateException( "Replacement retained an owner." );
            }
            tx.requireOne( "INSERT INTO " + TABLE + " (guid,bucket_guid,file_guid,operation_guid,reason) "
                    + "VALUES (?,?,?,?,?)", UUID.randomUUID().toString(), bucket, old.getGuid(), operation, reason );
        }
        return count;
    }

    /** Exclusive start only: no uploader in this process can own a prior staging intent. */
    public void resumeOnStartup() {
        this.mStore.compositionTransaction( tx -> tx.update( "UPDATE " + TABLE
                + " SET lease_until=NOW() WHERE status='RECLAIMING' AND lease_until>NOW()" ) );
        this.mStore.compositionTransaction( tx -> tx.update( "UPDATE " + TABLE
                + " SET next_retry_time=NOW() WHERE status='PENDING' AND reason='STAGING' AND retry_count=0"
                + " AND next_retry_time>NOW()" ) );
    }

    public void sweep() {
        // Bound each pass by a high-water mark. Busy rows are revisited on the next pass.
        if ( this.mnAfter == 0 ) {
            this.mnThrough = this.mStore.compositionTransaction( tx -> tx.first( "SELECT COALESCE(MAX(id),0) FROM " + TABLE,
                    row -> row.getLong( 1 ) ) );
        }
        List<Pending> page = this.mStore.compositionTransaction( tx -> tx.list(
                "SELECT id,file_guid FROM " + TABLE + " WHERE " + DUE + " AND id>? AND id<=? ORDER BY id LIMIT ?",
                row -> new Pending( row.getLong( 1 ), GUIDs.GUID128( row.getString( 2 ) ) ),
                this.mnAfter, this.mnThrough, this.mPolicy.mnBatchSize ) );
        for ( Pending item : page ) {
            this.mnAfter = item.mnId;
            this.reclaim( item.mFile, false );
        }
        if ( page.size() < this.mPolicy.mnBatchSize || this.mnAfter >= this.mnThrough ) {
            this.mnAfter = 0;
        }
    }

    private static final class Pending {
        final long mnId;
        final GUID mFile;

        Pending( long id, GUID file ) {
            this.mnId = id;
            this.mFile = file;
        }
    }

    /** Best effort after commit. A failed cleanup must not turn a successful publish into a failure. */
    public void reclaim( GUID id, boolean abandonedStage ) {
        // Avoid upgrading a caller-owned namespace read lock. The worker can retry later.
        if ( UofsPublication.namespace().getReadHoldCount() > 0
                && !UofsPublication.namespace().isWriteLockedByCurrentThread() ) {
            return;
        }
        if ( !begin( id ) ) {
            return;
        }
        String token = UUID.randomUUID().toString();
        try {
            GUID bucket = this.mStore.compositionTransaction( tx -> {
                String condition;
                if ( abandonedStage ) {
                    condition = "(reason='STAGING' AND status='PENDING')";
                }
                else {
                    condition = DUE;
                }
                if ( tx.update( "UPDATE " + TABLE + " SET status='RECLAIMING',claim_token=?,"
                        + "lease_until=DATE_ADD(NOW(),INTERVAL ? SECOND) WHERE file_guid=? AND " + condition,
                        token, this.mPolicy.mnLeaseSeconds, id ) != 1 ) {
                    return null;
                }
                return tx.first( "SELECT bucket_guid FROM " + TABLE + " WHERE file_guid=? AND claim_token=?",
                        row -> GUIDs.GUID128( row.getString( 1 ) ), id, token );
            } );
            if ( bucket != null ) {
                this.destroy( id, bucket, token );
            }
        }
        catch ( RuntimeException failure ) {
            LOG.log( Level.WARNING, "Deferred UOFS cleanup: " + id, failure );
            try {
                if ( MediumUnavailableException.causedByMedium( failure ) ) {
                    // Waiting for a mount must not exhaust the retry allowance for actual deletion errors.
                    this.mStore.compositionTransaction( tx -> tx.update( "UPDATE " + TABLE
                            + " SET status='PENDING',claim_token=NULL,lease_until=NULL,last_error='MEDIUM_UNAVAILABLE',"
                            + "next_retry_time=DATE_ADD(NOW(),INTERVAL ? SECOND) WHERE file_guid=? AND claim_token=?",
                            this.mPolicy.mnRetrySeconds, id, token ) );
                    return;
                }
                this.mStore.compositionTransaction( tx -> tx.update( "UPDATE " + TABLE
                        + " SET status=IF(retry_count>=?,'REVIEW','PENDING'),claim_token=NULL,lease_until=NULL,"
                        + "next_retry_time=DATE_ADD(NOW(),INTERVAL ? SECOND),retry_count=retry_count+1,last_error=? "
                        + "WHERE file_guid=? AND claim_token=?", this.mPolicy.mnMaxAttempts - 1,
                        this.mPolicy.mnRetrySeconds, failure.getClass().getSimpleName(), id, token ) );
            }
            catch ( RuntimeException unavailable ) {
                LOG.log( Level.WARNING, "UOFS reclaim lease will expire: " + id, unavailable );
            }
        }
        finally {
            unpin( id );
        }
    }

    private void destroy( GUID id, GUID bucket, String token ) {
        var lock = UofsPublication.namespace().writeLock();
        lock.lock();
        try {
            Boolean exists = this.mStore.compositionTransaction( tx -> {
                if ( tx.first( "SELECT id FROM " + TABLE + " WHERE file_guid=? AND claim_token=? "
                        + "AND lease_until>NOW() FOR UPDATE", row -> row.getLong( 1 ), id, token ) == null ) {
                    return null;
                }
                Integer owned = tx.first( "SELECT IF(bucket_guid=? AND BINARY name=CONCAT('.uofs-stage-',guid),1,0) "
                        + "FROM hydra_uofs_files WHERE guid=? FOR UPDATE", row -> row.getInt( 1 ), bucket, id );
                if ( Integer.valueOf( 0 ).equals( owned ) || tx.first(
                        "SELECT 1 FROM hydra_uofs_node_tree WHERE guid=? UNION ALL "
                        + "SELECT 1 FROM hydra_uofs_staging_file_segment WHERE file_guid=? UNION ALL "
                        + "SELECT 1 FROM hydra_uofs_fat_chunk WHERE file_guid=? AND NOT (bucket_guid<=>?) LIMIT 1",
                        row -> 1, id, id, id, bucket ) != null ) {
                    tx.requireOne( "UPDATE " + TABLE + " SET status='REVIEW',claim_token=NULL,lease_until=NULL,"
                            + "last_error='Ownership conflict' WHERE file_guid=? AND claim_token=?", id, token );
                    return null;
                }
                JournalHandoff.requireSettled( tx, id );
                return owned != null;
            } );
            if ( exists == null ) {
                return;
            }
            if ( exists ) {
                this.mFs.remove( id, this.mVolumes );
            }
            this.mStore.compositionTransaction( tx -> {
                JournalHandoff.finish( tx, id, bucket, JournalHandoff.Owner.RECLAIM );
                tx.requireOne( "DELETE FROM " + TABLE + " WHERE file_guid=? AND claim_token=? AND status='RECLAIMING'",
                        id, token );
                return null;
            } );
        }
        finally {
            lock.unlock();
        }
    }
}
