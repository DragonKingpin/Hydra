package com.pinecone.hydra.storage.file.journal.recovery;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.journal.Journal;
import com.pinecone.hydra.storage.file.source.CompositionScope;

/** Only the durable owner may acknowledge disposal of a private file. No S3 session knowledge here. */
public final class JournalHandoff {
    private JournalHandoff() {
    }

    public enum Owner { RECLAIM, SEGMENT, LIVE, MISSING, CONFLICT }

    public static Owner owner( CompositionScope tx, Journal journal ) {
        GUID id = journal.getFileGuid();
        GUID bucket = journal.getBucketGuid();
        String name = tx.first( "SELECT name FROM hydra_uofs_files WHERE guid=? AND bucket_guid=? FOR UPDATE",
                row -> row.getString( 1 ), id, bucket );
        if ( name == null && tx.first( "SELECT 1 FROM hydra_uofs_files WHERE guid=?", r -> 1, id ) != null ) {
            return Owner.CONFLICT;
        }
        boolean linked = tx.first( "SELECT 1 FROM hydra_uofs_node_tree WHERE guid=? LIMIT 1", r -> 1, id ) != null;
        String reason = tx.first( "SELECT IF(bucket_guid=? AND status<>'REVIEW',reason,'INVALID') "
                + "FROM hydra_uofs_file_reclaim_intent WHERE file_guid=? FOR UPDATE", r -> r.getString( 1 ), bucket, id );
        Integer segment = tx.first( "SELECT IF(s.bucket_guid=? AND (s.status IN ('WRITING','CANDIDATE') OR ?='DELETE') "
                + "AND EXISTS(SELECT 1 FROM hydra_uofs_journal j WHERE j.guid=s.composition_guid "
                + "AND j.bucket_guid=s.bucket_guid AND j.journal_type='COMPOSE'),1,0) "
                + "FROM hydra_uofs_staging_file_segment s WHERE s.file_guid=? FOR UPDATE", r -> r.getInt( 1 ), bucket, journal.getJournalType().name(), id );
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

    public static void hold( CompositionScope tx, Journal journal, Owner owner ) {
        if ( owner == Owner.SEGMENT ) {
            tx.update( "UPDATE hydra_uofs_staging_file_segment SET expire_time=DATE_SUB(NOW(),INTERVAL 1 SECOND) "
                    + "WHERE file_guid=? AND bucket_guid=? AND status='WRITING'", journal.getFileGuid(), journal.getBucketGuid() );
        }
        tx.requireOne( "UPDATE hydra_uofs_journal SET error_message=? WHERE guid=? AND bucket_guid=? "
                + "AND file_guid=? AND journal_status=? AND journal_type<>'COMPOSE'",
                "Recovery owner: " + owner, journal.getGuid(), journal.getBucketGuid(), journal.getFileGuid(),
                journal.getJournalStatus().name() );
    }

    public static void requireSettled( CompositionScope tx, GUID file ) {
        if ( tx.first( "SELECT 1 FROM hydra_volume_capacity_reservation WHERE file_guid=? LIMIT 1",
                r -> 1, file ) != null ) {
            throw new IllegalStateException( "Pending volume settlement." );
        }
    }

    // Must run in the transaction which removes the reclaim intent or the segment.
    public static void finish( CompositionScope tx, GUID file, GUID bucket, Owner owner ) {
        if ( tx.first( "SELECT 1 FROM hydra_volume_capacity_reservation WHERE file_guid=? "
                + "UNION ALL SELECT 1 FROM hydra_uofs_fat_chunk WHERE file_guid=? "
                + "UNION ALL SELECT 1 FROM hydra_uofs_files WHERE guid=? "
                + "UNION ALL SELECT 1 FROM hydra_uofs_nodes WHERE guid=? LIMIT 1", r -> 1, file, file, file, file ) != null ) {
            throw new IllegalStateException( "Private file disposal still pending." );
        }
        String match = " WHERE j.bucket_guid=? AND j.file_guid=? AND j.journal_type<>'COMPOSE' "
                + "AND j.journal_status IN ('PREPARED','WRITING') AND j.error_message=?";
        String marker = "Recovery owner: " + owner;
        tx.update( "UPDATE hydra_uofs_journal j JOIN hydra_uofs_journal_item i ON i.journal_guid=j.guid "
                + "AND i.bucket_guid=j.bucket_guid SET i.item_status=IF(j.journal_type='DELETE','APPLIED','ROLLED_BACK')"
                + match, bucket, file, marker );
        tx.update( "UPDATE hydra_uofs_journal j SET j.journal_status=IF(j.journal_type='DELETE','COMMITTED','ABORTED'),"
                + "j.commit_time=IF(j.journal_type='DELETE',NOW(),NULL),j.error_message=NULL" + match, bucket, file, marker );
    }
}
