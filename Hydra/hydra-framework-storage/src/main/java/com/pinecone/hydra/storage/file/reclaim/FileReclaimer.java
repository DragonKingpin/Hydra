package com.pinecone.hydra.storage.file.reclaim;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.file.ReclaimPolicy;
import com.pinecone.hydra.storage.file.UofsPublication;
import com.pinecone.hydra.storage.file.entity.FileNode;
import com.pinecone.hydra.storage.file.journal.recovery.JournalHandoff;
import com.pinecone.hydra.storage.file.source.FileMasterManipulator;
import com.pinecone.hydra.storage.transaction.StorageTransactionScope;
import com.pinecone.hydra.storage.transaction.projection.ReclaimCandidate;
import com.pinecone.hydra.storage.volume.VolumeManager;
import com.pinecone.hydra.storage.volume.medium.MediumUnavailableException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/** The namespace switch and its detached file owner must commit together. */
public final class FileReclaimer {
    private static final Logger LOG = Logger.getLogger( FileReclaimer.class.getName() );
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

    public static void stage( StorageTransactionScope tx, GUID id, GUID bucket, ReclaimPolicy policy ) {
        tx.requireOne( tx.reclaim().stage( UUID.randomUUID().toString(), bucket, id, policy.mnStagingHours ) );
    }

    public static void publishStage( StorageTransactionScope tx, GUID id, GUID bucket ) {
        tx.requireOne( tx.reclaim().publishStage( id, bucket ) );
    }

    public static int replaceAndRetire( StorageTransactionScope tx, GUID id, GUID parent, GUID bucket, String name,
                                        FileNode old, GUID operation, String reason ) {
        int count = tx.files().replaceFile( id, parent, bucket, name, old.getGuid(),
                old.getDefinitionSize(), old.getChecksum(), old.getCrc32Xor() );
        // A multi-table UPDATE affects the edge, the previous file and the candidate.
        if ( count > 0 ) {
            if ( !tx.files().isDetached( old.getGuid(), bucket ) ) {
                throw new IllegalStateException( "Replacement retained an owner." );
            }
            tx.requireOne(
                    tx.reclaim().retire( UUID.randomUUID().toString(), bucket, old.getGuid(), operation, reason ) );
        }
        return count;
    }

    /** Exclusive start only: no uploader in this process can own a prior staging intent. */
    public void resumeOnStartup() {
        this.mStore.storageTransaction( tx -> tx.reclaim().expireLeases() );
        this.mStore.storageTransaction( tx -> tx.reclaim().resumeStaging() );
    }

    public void sweep() {
        // Bound each pass by a high-water mark. Busy rows are revisited on the next pass.
        if ( this.mnAfter == 0 ) {
            this.mnThrough = this.mStore.storageTransaction( tx -> tx.reclaim().highWater() );
        }
        List<ReclaimCandidate> page = this.mStore.storageTransaction(
                tx -> tx.reclaim().due( this.mnAfter, this.mnThrough, this.mPolicy.mnBatchSize ) );
        for ( ReclaimCandidate item : page ) {
            this.mnAfter = item.mnId;
            this.reclaim( item.mFile, false );
        }
        if ( page.size() < this.mPolicy.mnBatchSize || this.mnAfter >= this.mnThrough ) {
            this.mnAfter = 0;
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
            GUID bucket = this.mStore.storageTransaction( tx -> {
                if ( tx.reclaim().claim( token, this.mPolicy.mnLeaseSeconds, id, abandonedStage ) != 1 ) {
                    return null;
                }
                return tx.reclaim().owner( id, token );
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
                    this.mStore.storageTransaction(
                            tx -> tx.reclaim().defer( this.mPolicy.mnRetrySeconds, id, token ) );
                    return;
                }
                this.mStore.storageTransaction( tx -> tx.reclaim().retry(
                                this.mPolicy.mnMaxAttempts - 1, this.mPolicy.mnRetrySeconds,
                                failure.getClass().getSimpleName(), id, token ) );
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
            Boolean exists = this.mStore.storageTransaction( tx -> {
                if ( tx.reclaim().lockClaim( id, token ) == null ) {
                    return null;
                }
                Integer owned = tx.reclaim().lockStaged( bucket, id );
                if ( Integer.valueOf( 0 ).equals( owned ) || tx.reclaim().conflictingOwner( id, bucket ) != null ) {
                    tx.requireOne( tx.reclaim().review( id, token ) );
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
            this.mStore.storageTransaction( tx -> {
                JournalHandoff.finish( tx, id, bucket, JournalHandoff.Owner.RECLAIM );
                tx.requireOne( tx.reclaim().finish( id, token ) );
                return null;
            } );
        }
        finally {
            lock.unlock();
        }
    }
}
