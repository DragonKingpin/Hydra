package com.pinecone.hydra.storage.file.journal.recovery;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.journal.Journal;
import com.pinecone.hydra.storage.transaction.StorageTransactionScope;

/** Only the durable owner may acknowledge disposal of a private file. No S3 session knowledge here. */
public final class JournalHandoff {
    private JournalHandoff() {
    }

    public enum Owner { RECLAIM, SEGMENT, LIVE, MISSING, CONFLICT }

    public static Owner owner( StorageTransactionScope tx, Journal journal ) {
        GUID id = journal.getFileGuid();
        GUID bucket = journal.getBucketGuid();
        String name = tx.handoff().lockName( id, bucket );
        if ( name == null && tx.handoff().fileExists( id ) != null ) {
            return Owner.CONFLICT;
        }
        boolean linked = tx.handoff().linked( id ) != null;
        String reason = tx.handoff().lockReason( bucket, id );
        Integer segment = tx.handoff().lockSegment( bucket, journal.getJournalType().name(), id );
        if ( reason != null ) {
            if ( linked || segment != null || !("STAGING".equals( reason ) || "REPLACED".equals( reason )
                    || "COMPOSED".equals( reason )) || name != null && !name.equals( ".uofs-stage-" + id ) ) {
                return Owner.CONFLICT;
            }
            return Owner.RECLAIM;
        }
        if ( segment != null ) {
            if ( !linked && segment == 1 && (name == null || name.equals( ".uofs-mpu-" + id )) ) {
                return Owner.SEGMENT;
            }
            return Owner.CONFLICT;
        }
        if ( linked && name != null ) {
            return Owner.LIVE;
        }
        if ( !linked && name == null ) {
            return Owner.MISSING;
        }
        return Owner.CONFLICT;
    }

    public static void hold( StorageTransactionScope tx, Journal journal, Owner owner ) {
        if ( owner == Owner.SEGMENT ) {
            tx.handoff().expireSegment( journal.getFileGuid(), journal.getBucketGuid() );
        }
        tx.requireOne( tx.handoff().hold(
                "Recovery owner: " + owner, journal.getGuid(), journal.getBucketGuid(),
                journal.getFileGuid(), journal.getJournalStatus().name() ) );
    }

    public static void requireSettled( StorageTransactionScope tx, GUID file ) {
        if ( tx.handoff().reserved( file ) != null ) {
            throw new IllegalStateException( "Pending volume settlement." );
        }
    }

    // Must run in the transaction which removes the reclaim intent or the segment.
    public static void finish( StorageTransactionScope tx, GUID file, GUID bucket, Owner owner ) {
        if ( tx.handoff().hasArtifacts( file ) != null ) {
            throw new IllegalStateException( "Private file disposal still pending." );
        }
        String marker = "Recovery owner: " + owner;
        tx.handoff().finishItems( bucket, file, marker );
        tx.handoff().finishJournals( bucket, file, marker );
    }
}
