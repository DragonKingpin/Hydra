package com.pinecone.hydra.storage.file.composition;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.file.entity.FileNode;
import com.pinecone.hydra.storage.file.entity.GenericFileNode;
import com.pinecone.hydra.storage.file.reclaim.FileReclaimer;
import com.pinecone.hydra.storage.file.staging.StagingFileSegment;
import com.pinecone.hydra.storage.transaction.StorageTransactionScope;
import com.pinecone.hydra.storage.transaction.projection.ChunkExtent;
import com.pinecone.ulf.util.guid.GUIDs;

import java.util.List;

final class FatComposition {
    private final GUID mParent;
    private final GUID mBucket;
    private final String mName;
    private final GenericFileNode mTarget;
    private final FileNode mPrevious;

    FatComposition( KOMFileSystem fs, GUID bucket, String path, ElementNode previous ) {
        String relative;
        if ( path.startsWith( "/" ) ) {
            relative = path.substring( 1 );
        }
        else {
            relative = path;
        }
        int split = relative.lastIndexOf( '/' );
        ElementNode parent = fs.queryElement( relative.substring( 0, split ) );
        if ( parent == null || parent.evinceFolder() == null || !bucket.equals( parent.getBucketGuid() )
                || ( previous != null && !( previous instanceof FileNode ) ) ) {
            throw new IllegalStateException( "Invalid composition target." );
        }
        this.mParent = parent.getGuid();
        this.mBucket = bucket;
        this.mName = relative.substring( split + 1 );
        this.mPrevious = (FileNode) previous;
        this.mTarget = new GenericFileNode( fs );
        this.mTarget.setBucketGuid( bucket );
        this.mTarget.setName( ".uofs-stage-" + this.mTarget.getGuid() );
        this.mTarget.setUpdateTime( java.time.LocalDateTime.now() );
    }

    GUID publish( StorageTransactionScope tx, List<StagingFileSegment> selected, GUID operation ) {
        if ( tx.files().lockParent( this.mParent ) == null ) {
            throw new IllegalStateException( "Missing publication parent." );
        }
        GUID id;
        if ( selected.size() == 1 ) {
            StagingFileSegment segment = selected.get( 0 );
            id = GUIDs.GUID128( segment.file );
            if ( !tx.files().isDetached( id, this.mBucket ) ) {
                throw new IllegalStateException( "Source is no longer private." );
            }
            tx.requireOne( tx.fat().promoteDetached( id, this.mBucket, segment.length ) );
            tx.requireOne( tx.fat().consumeSegment( segment.guid, id ) );
        }
        else {
            id = this.transfer( tx, selected );
        }
        this.publishEdge( tx, id, operation );
        return id;
    }

    private GUID transfer( StorageTransactionScope tx, List<StagingFileSegment> selected ) {
        GUID id = this.mTarget.getGuid();
        FileCompositionService.insertDetached( tx, this.mTarget );
        long offset = 0, index = 0, checksum = 0, crc = 0;
        for ( StagingFileSegment segment : selected ) {
            GUID source = GUIDs.GUID128( segment.file );
            if ( !tx.files().isDetached( source, this.mBucket ) ) {
                throw new IllegalStateException( "Expected a private segment." );
            }
            List<ChunkExtent> chunks = tx.fat().readChunks( source, this.mBucket );
            long local = 0;
            for ( int n = 0; n < chunks.size(); ++n ) {
                ChunkExtent chunk = chunks.get( n );
                if ( chunk.mnIndex != n || chunk.mnOffset != local || chunk.mnSize < 0 ) {
                    throw new IllegalStateException( "Invalid chunk layout." );
                }
                local = Math.addExact( local, chunk.mnSize );
                checksum += chunk.mnChecksum;
                crc ^= chunk.mnCrc;
            }
            if ( chunks.isEmpty() || local != segment.length
                    || tx.fat().rebindChunks( id, index, offset, source, this.mBucket ) != chunks.size() ) {
                throw new IllegalStateException( "Incomplete chunk transfer." );
            }
            index += chunks.size();
            offset = Math.addExact( offset, local );
            // Ownership has moved. No physical release or recursive deletion of the old object prefix.
            tx.requireOne( tx.fat().deleteSourceFile( source, this.mBucket ) );
            tx.requireOne( tx.fat().deleteSourceNode( source, this.mBucket ) );
            tx.requireOne( tx.fat().consumeReserved( segment.guid, source ) );
        }
        tx.requireOne( tx.fat().publishSize( offset, checksum, crc, id ) );
        return id;
    }

    private void publishEdge( StorageTransactionScope tx, GUID id, GUID operation ) {
        if ( this.mPrevious == null ) {
            if ( tx.files().publishNewFile( id, this.mParent, this.mBucket, this.mName ) != 1 ) {
                throw new IllegalStateException( "Target appeared during composition." );
            }
            tx.files().rename( id, this.mName );
        }
        else if ( FileReclaimer.replaceAndRetire( tx, id, this.mParent, this.mBucket, this.mName, this.mPrevious,
                operation, "COMPOSED" ) == 0 ) {
            throw new IllegalStateException( "Target changed during composition." );
        }
    }
}
