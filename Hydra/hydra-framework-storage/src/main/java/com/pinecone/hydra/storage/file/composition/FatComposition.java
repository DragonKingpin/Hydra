package com.pinecone.hydra.storage.file.composition;

import com.pinecone.hydra.storage.file.reclaim.FileReclaimer;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.file.entity.FileNode;
import com.pinecone.hydra.storage.file.entity.GenericFileNode;
import com.pinecone.hydra.storage.file.source.CompositionScope;
import com.pinecone.hydra.storage.file.staging.StagingFileSegment;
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

    GUID publish( CompositionScope tx, List<StagingFileSegment> selected, GUID operation ) {
        if ( tx.files.lockParent( this.mParent ) == null ) {
            throw new IllegalStateException( "Missing publication parent." );
        }
        GUID id;
        if ( selected.size() == 1 ) {
            StagingFileSegment segment = selected.get( 0 );
            id = GUIDs.GUID128( segment.file );
            if ( !tx.files.isDetached( id, this.mBucket ) ) {
                throw new IllegalStateException( "Source is no longer private." );
            }
            tx.requireOne( "UPDATE hydra_uofs_files SET name=CONCAT('.uofs-stage-',guid) WHERE guid=? AND bucket_guid=? "
                    + "AND name=CONCAT('.uofs-mpu-',guid) AND definition_size=?", id, this.mBucket, segment.length );
            tx.requireOne( "DELETE FROM hydra_uofs_staging_file_segment WHERE guid=? AND file_guid=? "
                    + "AND status IN ('RESERVED','CANDIDATE')", segment.guid, id );
        }
        else {
            id = this.transfer( tx, selected );
        }
        this.publishEdge( tx, id, operation );
        return id;
    }

    private GUID transfer( CompositionScope tx, List<StagingFileSegment> selected ) {
        GUID id = this.mTarget.getGuid();
        FileCompositionService.insertDetached( tx, this.mTarget );
        long offset = 0, index = 0, checksum = 0, crc = 0;
        for ( StagingFileSegment segment : selected ) {
            GUID source = GUIDs.GUID128( segment.file );
            if ( !tx.files.isDetached( source, this.mBucket ) ) {
                throw new IllegalStateException( "Expected a private segment." );
            }
            List<long[]> chunks = tx.list( "SELECT chunk_index,logical_offset,valid_size,checksum,crc32 "
                    + "FROM hydra_uofs_fat_chunk WHERE file_guid=? AND bucket_guid=? ORDER BY chunk_index FOR UPDATE",
                    r -> new long[]{r.getLong( 1 ), r.getLong( 2 ), r.getLong( 3 ), r.getLong( 4 ), r.getLong( 5 )},
                    source, this.mBucket );
            long local = 0;
            for ( int n = 0; n < chunks.size(); ++n ) {
                long[] chunk = chunks.get( n );
                if ( chunk[0] != n || chunk[1] != local || chunk[2] < 0 ) {
                    throw new IllegalStateException( "Invalid chunk layout." );
                }
                local = Math.addExact( local, chunk[2] );
                checksum += chunk[3];
                crc ^= chunk[4];
            }
            if ( chunks.isEmpty() || local != segment.length || tx.update(
                    "UPDATE hydra_uofs_fat_chunk SET file_guid=?,chunk_index=chunk_index+?,logical_offset=logical_offset+? "
                    + "WHERE file_guid=? AND bucket_guid=?", id, index, offset, source, this.mBucket ) != chunks.size() ) {
                throw new IllegalStateException( "Incomplete chunk transfer." );
            }
            index += chunks.size();
            offset = Math.addExact( offset, local );
            // Ownership has moved. No physical release or recursive deletion of the old object prefix.
            tx.requireOne( "DELETE FROM hydra_uofs_files WHERE guid=? AND bucket_guid=? AND name=CONCAT('.uofs-mpu-',guid)",
                    source, this.mBucket );
            tx.requireOne( "DELETE FROM hydra_uofs_nodes WHERE guid=? AND bucket_guid=?", source, this.mBucket );
            tx.requireOne( "DELETE FROM hydra_uofs_staging_file_segment WHERE guid=? AND file_guid=? AND status='RESERVED'",
                    segment.guid, source );
        }
        tx.requireOne( "UPDATE hydra_uofs_files SET definition_size=?,logic_size=?,physical_size=?,checksum=?,crc32_xor=? "
                + "WHERE guid=?", offset, offset, offset, checksum, crc, id );
        return id;
    }

    private void publishEdge( CompositionScope tx, GUID id, GUID operation ) {
        if ( this.mPrevious == null ) {
            if ( tx.files.publishNewFile( id, this.mParent, this.mBucket, this.mName ) != 1 ) {
                throw new IllegalStateException( "Target appeared during composition." );
            }
            tx.files.rename( id, this.mName );
        }
        else if ( FileReclaimer.replaceAndRetire( tx, id, this.mParent, this.mBucket, this.mName, this.mPrevious,
                operation, "COMPOSED" ) == 0 ) {
            throw new IllegalStateException( "Target changed during composition." );
        }
    }
}
