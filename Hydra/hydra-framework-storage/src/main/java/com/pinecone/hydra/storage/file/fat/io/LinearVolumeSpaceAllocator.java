package com.pinecone.hydra.storage.file.fat.io;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.fat.source.FileChunkLocationManipulator;

import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** One instance per volume manager. A reservation bridges the gap between allocation and FAT publication. */
public class LinearVolumeSpaceAllocator implements VolumeSpaceAllocator {
    private final FileChunkLocationManipulator mLocations;
    private final ConcurrentMap<GUID, TreeSet<Long>> mPendingEnds = new ConcurrentHashMap<>();

    public LinearVolumeSpaceAllocator( FileChunkLocationManipulator locations ) {
        this.mLocations = locations;
    }

    @Override
    public long allocate( GUID volumeGuid, long lengthBytes ) {
        if ( lengthBytes < 0 ) {
            throw new IllegalArgumentException( "Negative extent size." );
        }
        TreeSet<Long> ends = this.mPendingEnds.computeIfAbsent( volumeGuid, id -> new TreeSet<>() );
        synchronized ( ends ) {
            Long committed = this.mLocations.getMaxEndOffsetByVolumeGuid( volumeGuid );
            long committedEnd = 0L;
            if ( committed != null ) {
                committedEnd = committed;
            }
            long reservedEnd = 0L;
            if ( !ends.isEmpty() ) {
                reservedEnd = ends.last();
            }
            long start = Math.max( committedEnd, reservedEnd);
            if ( lengthBytes > 0 ) {
                ends.add( Math.addExact( start, lengthBytes ) );
            }
            return start;
        }
    }

    @Override
    public void finish( GUID volumeGuid, long offset, long lengthBytes ) {
        if ( lengthBytes == 0 ) {
            return;
        }
        TreeSet<Long> ends = this.mPendingEnds.get( volumeGuid );
        synchronized ( ends ) {
            ends.remove( Math.addExact( offset, lengthBytes ) );
        }
    }
}
