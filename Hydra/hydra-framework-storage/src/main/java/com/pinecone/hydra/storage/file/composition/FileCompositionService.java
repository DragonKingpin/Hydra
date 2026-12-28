package com.pinecone.hydra.storage.file.composition;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.bucket.Bucket;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.file.PublicationParents;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.file.entity.FileNode;
import com.pinecone.hydra.storage.file.entity.GenericFileNode;
import com.pinecone.hydra.storage.file.external.ExternalFile;
import com.pinecone.hydra.storage.file.journal.recovery.JournalHandoff;
import com.pinecone.hydra.storage.file.reclaim.FileReclaimer;
import com.pinecone.hydra.storage.file.remove.ParentPruneMode;
import com.pinecone.hydra.storage.file.remove.ParentPruning;
import com.pinecone.hydra.storage.file.source.FileMasterManipulator;
import com.pinecone.hydra.storage.file.staging.StagingFileSegment;
import com.pinecone.hydra.storage.file.transmit.channel.UFileChannel;
import com.pinecone.hydra.storage.file.transmit.channel.UFileOpenOption;
import com.pinecone.hydra.storage.transaction.StorageTransactionScope;
import com.pinecone.hydra.storage.volume.VolumeManager;
import com.pinecone.hydra.storage.volume.core.VolumeMappingMode;
import com.pinecone.hydra.system.ko.UOIUtils;
import com.pinecone.ulf.util.guid.GUIDs;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** Single-writer UOFS composition. No protocol identifiers or protocol checksums live here. */
public final class FileCompositionService {
    private final KOMFileSystem mFs;
    private final VolumeManager mVolumes;
    private final FileMasterManipulator mStore;
    private final GUID mBucket;
    private final GUID mVolume;
    private final String mPath;
    private final String mOperation;
    private final Path mNative;
    private final Bucket destination;

    private String binding() {
        String value;
        if ( this.mNative == null ) {
            value = "volume:" + this.mVolume;
        }
        else {
            value = "native:" + this.mNative;
        }
        return "stage1:" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                value.getBytes( StandardCharsets.UTF_8 ) ) + ":";
    }

    private String verifyBinding( StorageTransactionScope tx ) {
        String proof = tx.composition().binding( this.mOperation, this.mBucket );
        if ( proof != null && !proof.startsWith( this.binding() ) ) {
            throw new IllegalStateException( "Composition storage changed." );
        }
        if ( proof == null ) {
            return "";
        }
        return proof.substring( this.binding().length() );
    }

    public FileCompositionService( KOMFileSystem fs, VolumeManager volumes, Bucket bucket, String path, String operation ) {
        this.destination = bucket;
        this.mFs = fs;
        this.mVolumes = volumes;
        this.mStore = fs.getFileMasterManipulator();
        this.mBucket = bucket.getGuid();
        this.mVolume = bucket.getVolumeGuid();
        this.mPath = path;
        this.mOperation = UUID.fromString( operation ).toString();
        ElementNode current = fs.queryElement( path );
        if ( current instanceof ExternalFile ) {
            this.mNative = ( (ExternalFile) current ).getNativeFile().toPath().toAbsolutePath().normalize();
        }
        else {
            this.mNative = null;
        }
    }

    public void begin( StorageTransactionScope tx ) {
        String state = tx.lifecycle().lockStatus( this.mBucket );
        if ( !"READY".equals( state ) ) {
            throw new IllegalStateException( "Bucket unavailable." );
        }
        tx.requireOne( tx.composition().begin( this.mOperation, this.mBucket, this.mPath, this.binding() ) );
    }

    public String state( StorageTransactionScope tx ) {
        return tx.composition().lockState( this.mOperation, this.mBucket, this.mPath );
    }

    static void insertDetached( StorageTransactionScope tx, GenericFileNode node ) {
        tx.files().insertDetachedNode( node.getGuid(), node.getBucketGuid(),
                UOIUtils.createLocalJavaClass( GenericFileNode.class.getName() ).toString() );
        tx.files().insert( node );
    }

    private StagingFileSegment allocate( long length, boolean candidate ) {
        String id = UUID.randomUUID().toString();
        return this.mStore.storageTransaction( tx -> {
            if ( !"WRITING".equals( this.state( tx ) ) ) {
                throw new IllegalStateException( "The composition is not writable." );
            }
            this.verifyBinding( tx );
            GUID file = null;
            Path storage = null;
            String identity = null;
            long offset = 0;
            if ( this.mNative == null ) {
                GenericFileNode node = new GenericFileNode( this.mFs );
                node.setBucketGuid( this.mBucket );
                file = node.getGuid();
                node.setName( ".uofs-mpu-" + file );
                node.setUpdateTime( LocalDateTime.now() );
                insertDetached( tx, node );
            }
            else {
                // Allocation order, never a guessed part size, determines non-overlapping physical ranges.
                StagingFileSegment tail;
                if ( candidate ) {
                    tail = null;
                }
                else {
                    tail = tx.composition().lastSegment( this.mOperation, this.mBucket );
                }
                try {
                    if ( tail != null ) {
                        NativeComposition.verify( tail, this.mNative );
                        storage = tail.storage;
                        identity = tail.identity;
                        offset = Math.addExact( tail.offset, tail.length );
                    }
                    else {
                        storage = this.mNative.resolveSibling( ".uofs-mpu-" + id );
                        try ( PublicationParents parents = new PublicationParents( this.mFs, this.destination, this.mPath ) ) {
                            parents.stage();
                            String created = parents.rollbackProof();
                            if ( !created.isEmpty() ) {
                                tx.requireOne(
                                        tx.composition().recordParents( this.binding() + created, this.mOperation ) );
                            }
                            identity = NativeComposition.create( storage );
                            parents.committed();
                        }
                    }
                }
                catch ( IOException e ) {
                    throw new UncheckedIOException( e );
                }
            }
            String storageType = "FILE";
            String storageKey = null;
            if ( storage != null ) {
                storageType = "NATIVE";
                storageKey = storage.toString();
            }
            String status = "WRITING";
            if ( candidate ) {
                status = "CANDIDATE";
            }
            tx.requireOne( tx.composition().insertSegment(
                    id, this.mOperation, this.mBucket, storageType, file, storageKey, identity, offset,
                    length, status, this.mFs.getConfig().getReclaimPolicy().mnSegmentHours ) );
            return tx.composition().segment( this.mOperation, this.mBucket, id );
        } );
    }

    private FileNode file( StagingFileSegment segment ) throws IOException {
        GUID id = GUIDs.GUID128( segment.file );
        FileNode node = this.mStore.getFileManipulator().getFileNodeByGuid( id );
        if ( node == null || !( ".uofs-mpu-" + id ).equals( node.getName() )
                || !this.mStore.getFileManipulator().isDetached( id, this.mBucket ) ) {
            throw new IOException( "Missing private staging node." );
        }
        return node;
    }

    public String write( InputStream content, long length ) throws IOException {
        if ( length < 0 ) {
            throw new IllegalArgumentException( "Invalid segment length." );
        }
        StagingFileSegment segment = this.allocate( length, false );
        if ( segment.storage != null ) {
            NativeComposition.write( segment, this.mNative, content );
        }
        else {
            try ( UFileChannel channel = this.mFs.open( this.file( segment ), UFileOpenOption.CREATE, this.mVolumes ) ) {
                if ( channel.write( content, length ) != length || channel.size() != length ) {
                    throw new EOFException( "Incomplete staging write." );
                }
                channel.commit();
            }
        }
        return segment.guid;
    }

    public void seal( StorageTransactionScope tx, String id ) {
        tx.requireOne( tx.composition().seal( id, this.mOperation, this.mBucket ) );
    }

    public void reserve( StorageTransactionScope tx, String id ) {
        tx.requireOne( tx.composition().reserve( id, this.mOperation, this.mBucket ) );
    }

    private List<StagingFileSegment> segments( boolean reserved ) {
        return this.mStore.storageTransaction(
                tx -> tx.composition().segments( this.mOperation, this.mBucket, reserved ) );
    }

    public static final class Prepared {
        private final List<StagingFileSegment> ordered;
        private final StagingFileSegment candidate;
        private Prepared( List<StagingFileSegment> ordered, StagingFileSegment candidate ) {
            this.ordered = ordered;
            this.candidate = candidate;
        }
    }

    public Prepared prepare( List<String> ids, Function<String, OutputStream> observers ) throws IOException {
        Map<String, StagingFileSegment> byId = new HashMap<>();
        for ( StagingFileSegment s : this.segments( true ) ) {
            byId.put( s.guid, s );
        }
        List<StagingFileSegment> ordered = new ArrayList<>();
        boolean direct = this.mNative != null;
        long size = 0;
        for ( String id : ids ) {
            StagingFileSegment s = byId.remove( id );
            if ( s == null || ( s.storage == null ) != ( this.mNative == null ) ) {
                throw new IOException( "Invalid reserved segment or changed mount." );
            }
            direct = direct && s.offset == size && ( ordered.isEmpty() || ordered.get( 0 ).storage.equals( s.storage ) );
            size = Math.addExact( size, s.length );
            ordered.add( s );
        }
        if ( ordered.isEmpty() || !byId.isEmpty() ) {
            throw new IOException( "Invalid composition manifest." );
        }
        StagingFileSegment candidate = null;
        if ( this.mNative != null ) {
            direct &= Files.size( ordered.get( 0 ).storage ) == size;
            if ( direct ) {
                candidate = ordered.get( 0 );
            }
            else {
                candidate = this.allocate( size, true );
            }
        }
        FileChannel output;
        if ( candidate == null || direct ) {
            output = null;
        }
        else {
            output = FileChannel.open( candidate.storage, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS );
        }
        try ( output ) {
            for ( StagingFileSegment s : ordered ) {
                try ( OutputStream sink = observers.apply( s.guid ) ) {
                    if ( s.storage != null ) {
                        NativeComposition.read( s, this.mNative, sink, output );
                    }
                    else {
                        try ( UFileChannel channel = this.mFs.open( this.file( s ), UFileOpenOption.READ, this.mVolumes ) ) {
                            if ( channel.size() != s.length || channel.read( sink ) != s.length ) {
                                throw new EOFException( "Incomplete frozen file." );
                            }
                        }
                    }
                }
            }
            if ( output != null ) {
                output.force( true );
            }
        }
        if ( this.mNative == null && ordered.size() > 1
                && this.mVolumes.loadVolume( this.mVolume ).getMappingMode() == VolumeMappingMode.VOLUME_DIRECT_OBJECT ) {
            // Object keys may encode the original file identity. Copy into a private file and promote it intact.
            StagingFileSegment copy = this.allocate( size, true );
            try ( UFileChannel out = this.mFs.open( this.file( copy ), UFileOpenOption.CREATE, this.mVolumes ) ) {
                for ( StagingFileSegment source : ordered ) {
                    try ( UFileChannel in = this.mFs.open( this.file( source ), UFileOpenOption.READ, this.mVolumes ) ) {
                        InputStream stream = new InputStream() {
                            @Override
                            public int read() throws IOException {
                                byte[] single = new byte[1];
                                if ( this.read( single, 0, 1 ) == 1 ) {
                                    return single[0] & 255;
                                }
                                return -1;
                            }

                            @Override
                            public int read( byte[] buffer, int start, int length ) throws IOException {
                                return in.read( ByteBuffer.wrap( buffer, start, Math.min( length, 1024 * 1024 ) ) );
                            }
                        };
                        if ( out.write( stream, source.length ) != source.length ) {
                            throw new EOFException( "Incomplete direct object composition." );
                        }
                    }
                }
                out.commit();
            }
            return new Prepared( List.of( copy ), null );
        }
        return new Prepared( ordered, candidate );
    }

    public void publish( Prepared plan, String attribute ) throws IOException {
        String digest = null;
        if ( plan.candidate != null ) {
            NativeComposition.verify( plan.candidate, this.mNative );
            digest = NativeReceipt.digest( plan.candidate.storage );
        }
        this.publish( plan, attribute, digest );
    }

    public void publish( Prepared plan, String attribute, String szDigest ) throws IOException {
        ElementNode old = this.mFs.queryElement( this.mPath );
        try ( var ignored = this.mFs.mutations().beforeMutation( old ) ) {
            this.publishCurrent( plan, attribute, szDigest, old );
        }
    }

    private void publishCurrent( Prepared plan, String attribute, String szDigest, ElementNode old ) throws IOException {
        if ( this.mNative != null ) {
            if ( !( old instanceof ExternalFile ) || !this.mNative.equals(
                    ( (ExternalFile) old ).getNativeFile().toPath().toAbsolutePath().normalize() ) ) {
                throw new IOException( "Native mount changed." );
            }
            StagingFileSegment candidate = plan.candidate;
            NativeReceipt receipt = NativeReceipt.prepare( candidate, this.mNative, szDigest, attribute );
            int claimed = this.mStore.storageTransaction( tx -> {
                this.verifyBinding( tx );
                return tx.composition().claimPublication( receipt.serialize(), this.mOperation );
            } );
            if ( claimed != 1 ) {
                throw new IOException( "Invalid publication claim." );
            }
            NativeComposition.publish( candidate, this.mNative );
            if ( !receipt.matches( this.mNative, candidate, false ) ) {
                throw new IOException( "Published native file changed." );
            }
            this.commitNative( receipt );
        }
        else {
            this.mVolumes.loadVolume( this.mVolume );
            FatComposition fat = new FatComposition( this.mFs, this.mBucket, this.mPath, old );
            String relative;
            if ( this.mPath.startsWith( "/" ) ) {
                relative = this.mPath.substring( 1 );
            }
            else {
                relative = this.mPath;
            }
            if ( old != null ) {
                this.mFs.invalidateFilePath( relative, old.getGuid() );
            }
            this.mStore.storageTransaction( tx -> {
                if ( !"WRITING".equals( this.state( tx ) ) ) {
                    throw new IllegalStateException( "Composition already closed." );
                }
                this.verifyBinding( tx );
                GUID id = fat.publish( tx, plan.ordered, GUIDs.GUID128( this.mOperation ) );
                tx.composition().recordAttribute( attribute, this.mOperation );
                this.commit( tx, id, "WRITING" );
                return null;
            } );
            if ( old != null ) {
                this.mFs.invalidateFilePath( relative, old.getGuid() );
                new FileReclaimer( this.mFs, this.mVolumes ).reclaim( old.getGuid(), false );
            }
        }
    }

    private void commitNative( NativeReceipt receipt ) {
        this.mStore.<Void>storageTransaction( tx -> {
            GUID key = null;
            if ( !receipt.legacy() ) {
                key = GUIDs.GUID128( receipt.lookup( this.mBucket.toString(), this.mPath ) );
            }
            this.commit( tx, key, "COMMITTING" );
            return null;
        } );
    }

    public static String attribute( KOMFileSystem fs, ElementNode file, GUID bucket, String szPath, String szDigest ) throws IOException {
        if ( !( file instanceof ExternalFile ) ) {
            return attribute( fs, file );
        }
        Path path = ( (ExternalFile) file ).getNativeFile().toPath();
        String stamp = NativeReceipt.stamp( path );
        if ( stamp == null ) {
            return null;
        }
        GUID key = GUIDs.GUID128( NativeReceipt.lookup( bucket.toString(), szPath, stamp ) );
        String value = fs.getFileMasterManipulator().storageTransaction(
                tx -> tx.composition().externalAttribute( bucket, key, szPath ) );
        if ( value == null ) {
            return NativeComposition.previousAttribute( path );
        }
        NativeReceipt receipt = NativeReceipt.parse( value );
        if ( receipt.current( stamp, szDigest ) && stamp.equals( NativeReceipt.stamp( path ) ) ) {
            return receipt.mszAttribute;
        }
        return null;
    }

    /** Optional provider attribute from the immutable publication receipt, never from a live upload. */
    public static String attribute( KOMFileSystem fs, ElementNode file ) throws IOException {
        if ( file instanceof ExternalFile ) {
            return NativeComposition.previousAttribute( ( (ExternalFile) file ).getNativeFile().toPath() );
        }
        if ( !( file instanceof FileNode ) ) {
            return null;
        }
        return fs.getFileMasterManipulator().storageTransaction(
                tx -> tx.composition().fileAttribute( file.getGuid() ) );
    }

    private void commit( StorageTransactionScope tx, GUID id, String expected ) {
        tx.requireOne( tx.composition().commitPublication( id, this.mOperation, expected ) );
    }

    /** Run exclusively after interruption. Uncertain native publication stays pinned. */
    public String reconcile() throws IOException {
        String state = this.mStore.storageTransaction( this::state );
        if ( !"COMMITTING".equals( state ) || this.mNative == null ) {
            return state;
        }
        String proof = this.mStore.storageTransaction(
                tx -> tx.composition().publicationProof( this.mOperation, this.mBucket, this.mPath ) );
        NativeReceipt receipt = NativeReceipt.parse( proof );
        StagingFileSegment candidate = this.mStore.storageTransaction(
                tx -> tx.composition().segment( this.mOperation, this.mBucket, receipt.mszCandidate ) );
        if ( candidate == null || candidate.storage == null || !candidate.storage.getParent().equals( this.mNative.getParent() ) ) {
            return state;
        }
        if ( Files.exists( this.mNative, LinkOption.NOFOLLOW_LINKS ) && receipt.matches( this.mNative, candidate, true ) ) {
            this.commitNative( receipt );
            return "COMMITTED";
        }
        // A still-present source is not proof that a hard-link publication never happened.
        return state;
    }

    public void unreserve( StorageTransactionScope tx ) {
        if ( !"WRITING".equals( this.state( tx ) ) ) {
            throw new IllegalStateException( "Cannot unwind a published composition." );
        }
        tx.composition().releaseReservations( this.mOperation );
    }

    /** Caller has excluded writers. Only private objects are released, never a published path. */
    public void collect( Set<String> keep, boolean abort ) throws IOException {
        String state = this.mStore.storageTransaction( this::state );
        if ( state == null || "COMMITTING".equals( state ) || ( abort && !"WRITING".equals( state ) && !"ABORTED".equals( state ) ) ) {
            throw new IOException( "Composition still pending." );
        }
        String rollback;
        if ( abort && "WRITING".equals( state ) ) {
            rollback = this.mStore.storageTransaction( this::verifyBinding );
        }
        else {
            rollback = "";
        }
        List<StagingFileSegment> all = this.segments( false );
        Set<Path> retained = new HashSet<>();
        for ( StagingFileSegment s : all ) {
            if ( keep.contains( s.guid ) && s.storage != null ) {
                retained.add( s.storage );
            }
        }
        for ( StagingFileSegment s : all ) {
            if ( keep.contains( s.guid ) ) {
                continue;
            }
            if ( "RESERVED".equals( s.status ) && !"COMMITTED".equals( state ) ) {
                throw new IOException( "Segment is reserved." );
            }
            if ( s.file != null ) {
                GUID id = GUIDs.GUID128( s.file );
                if ( this.mStore.getFileManipulator().getFileNodeByGuid( id ) != null ) {
                    this.file( s );
                    this.mStore.storageTransaction( tx -> {
                        JournalHandoff.requireSettled( tx, id );
                        return null;
                    } );
                    this.mFs.remove( id, this.mVolumes );
                }
            }
            else if ( !retained.contains( s.storage ) && !Files.notExists( s.storage, LinkOption.NOFOLLOW_LINKS ) ) {
                NativeComposition.discard( s, this.mNative );
            }
            this.mStore.storageTransaction( tx -> {
                if ( s.file != null ) {
                    JournalHandoff.finish( tx, GUIDs.GUID128( s.file ), this.mBucket, JournalHandoff.Owner.SEGMENT );
                }
                return tx.composition().deleteSegment( s.guid, this.mOperation );
            } );
        }
        if ( abort ) {
            if ( this.mNative != null && !rollback.isEmpty() ) {
                new ParentPruning( this.mFs, ParentPruneMode.PRUNE_EMPTY ).rollbackNative( this.mPath, this.mNative, rollback );
            }
            this.mStore.storageTransaction( tx -> tx.composition().abort( this.mOperation ) );
        }
    }
}
