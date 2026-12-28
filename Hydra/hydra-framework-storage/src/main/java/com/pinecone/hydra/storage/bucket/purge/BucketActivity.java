package com.pinecone.hydra.storage.bucket.purge;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.file.source.CompositionScope;

/** The preview is advisory. Admission repeats these checks under the bucket row lock. */
public final class BucketActivity {
    public static final String ADMITTED = "{\"cleanup\":\"ADMITTED\"}";
    static final String SUPERSEDED = "{\"cleanup\":\"SUPERSEDED\"}";

    private BucketActivity() {
    }

    public static void check( KOMFileSystem files, CompositionScope tx, GUID bucket ) {
        files.mutations().checkBucketIdle( tx, bucket );
        if ( tx.first( "SELECT 1 FROM hydra_uofs_journal WHERE bucket_guid=? "
                + "AND journal_status IN ('PREPARED','WRITING','COMMITTING') LIMIT 1", row -> 1, bucket ) != null
                || tx.first( "SELECT 1 FROM hydra_uofs_staging_file_segment WHERE bucket_guid=? LIMIT 1",
                        row -> 1, bucket ) != null
                || tx.first( "SELECT 1 FROM hydra_uofs_file_reclaim_intent WHERE bucket_guid=? LIMIT 1",
                        row -> 1, bucket ) != null
                || tx.first( "SELECT 1 FROM hydra_volume_capacity_reservation r JOIN hydra_uofs_files f "
                        + "ON f.guid=r.file_guid WHERE f.bucket_guid=? LIMIT 1", row -> 1, bucket ) != null ) {
            throw new IllegalStateException( "Bucket has unfinished writes or pending file reclamation." );
        }
        if ( tx.first( "SELECT 1 FROM hydra_uofs_transfer_task t WHERE t.status IN ('PREPARED','RUNNING','PAUSED') "
                + "AND (t.source_bucket_guid=? OR t.target_bucket_guid=? OR EXISTS "
                + "(SELECT 1 FROM hydra_uofs_transfer_item i WHERE i.task_guid=t.guid "
                + "AND (i.source_bucket_guid=? OR i.target_bucket_guid=?))) LIMIT 1",
                row -> 1, bucket, bucket, bucket, bucket ) != null ) {
            throw new IllegalStateException( "Bucket has unfinished transfers." );
        }
    }
}
