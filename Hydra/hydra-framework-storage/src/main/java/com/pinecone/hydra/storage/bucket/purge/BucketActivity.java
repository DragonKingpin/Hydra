package com.pinecone.hydra.storage.bucket.purge;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.transaction.StorageTransactionScope;

/** The preview is advisory. Admission repeats these checks under the bucket row lock. */
public final class BucketActivity {
    public static final String ADMITTED = "{\"cleanup\":\"ADMITTED\"}";
    static final String SUPERSEDED = "{\"cleanup\":\"SUPERSEDED\"}";

    private BucketActivity() {
    }

    public static void check( KOMFileSystem files, StorageTransactionScope tx, GUID bucket ) {
        files.mutations().checkBucketIdle( tx, bucket );
        if ( tx.lifecycle().activeJournal( bucket ) != null
                || tx.lifecycle().stagedSegments( bucket ) != null
                || tx.lifecycle().pendingReclaims( bucket ) != null
                || tx.lifecycle().pendingReservations( bucket ) != null ) {
            throw new IllegalStateException( "Bucket has unfinished writes or pending file reclamation." );
        }
        if ( tx.lifecycle().activeTransfers( bucket ) != null ) {
            throw new IllegalStateException( "Bucket has unfinished transfers." );
        }
    }
}
