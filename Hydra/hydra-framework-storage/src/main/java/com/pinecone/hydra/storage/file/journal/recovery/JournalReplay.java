package com.pinecone.hydra.storage.file.journal.recovery;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.file.entity.FileNode;
import com.pinecone.hydra.storage.file.fat.FatChunkInstrument;
import com.pinecone.hydra.storage.file.fat.entity.FileChunk;
import com.pinecone.hydra.storage.file.fat.entity.FileChunkLocation;
import com.pinecone.hydra.storage.file.fat.entity.FileChunkLocationType;
import com.pinecone.hydra.storage.file.fat.io.TitanFatChunkStore;
import com.pinecone.hydra.storage.file.journal.Journal;
import com.pinecone.hydra.storage.file.journal.JournalItem;
import com.pinecone.hydra.storage.file.journal.JournalItemStatus;
import com.pinecone.hydra.storage.file.journal.JournalItemType;
import com.pinecone.hydra.storage.file.journal.JournalPayloadParser;
import com.pinecone.hydra.storage.file.journal.JournalPayloads;
import com.pinecone.hydra.storage.file.journal.JournalStatus;
import com.pinecone.hydra.storage.file.journal.JournalType;
import com.pinecone.hydra.storage.file.source.CompositionScope;
import com.pinecone.hydra.storage.file.source.FileMasterManipulator;
import com.pinecone.hydra.storage.volume.UniformVolumeManager;
import com.pinecone.hydra.storage.volume.VolumeManager;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Only the exclusive storage host can replay a non-composition journal. */
public final class JournalReplay {
    private final FileMasterManipulator mStore;
    private final VolumeManager mVolumes;
    private final FatChunkInstrument mFat;
    private final TitanFatChunkStore mData;

    public JournalReplay( KOMFileSystem fs, VolumeManager volumes ) {
        this.mStore = fs.getFileMasterManipulator();
        this.mVolumes = volumes;
        this.mFat = fs.getFatChunkInstrument();
        this.mData = new TitanFatChunkStore( volumes );
    }

    private static void require( boolean ok ) {
        if ( !ok ) {
            throw new IllegalStateException( "Inconsistent journal or storage evidence." );
        }
    }

    private static final class Image {
        private final long mSize, mLogic, mPhysical, mChecksum, mCrc;

        Image( Journal journal, String json ) {
            JournalPayloadParser parser = new JournalPayloadParser();
            require( journal.getFileGuid().toString().equals( parser.stringValue( json, "guid" ) ) );
            this.mSize = parser.longValue( json, "definitionSize", -1 );
            this.mLogic = parser.longValue( json, "logicSize", -1 );
            this.mPhysical = parser.longValue( json, "physicalSize", -1 );
            this.mChecksum = parser.longValue( json, "checksum", Long.MIN_VALUE );
            this.mCrc = parser.longValue( json, "crc32Xor", -1 );
            require( this.mSize >= 0 && this.mLogic >= 0 && this.mPhysical >= 0
                    && this.mChecksum != Long.MIN_VALUE && this.mCrc >= 0 );
        }

        boolean matches( FileNode file ) {
            return file != null && file.getDefinitionSize() == this.mSize && file.getLogicSize() == this.mLogic
                    && file.getPhysicalSize() == this.mPhysical && file.getChecksum() == this.mChecksum
                    && file.getCrc32Xor() == this.mCrc;
        }

        void restore( CompositionScope tx, Journal journal ) {
            tx.requireOne( "UPDATE hydra_uofs_files SET definition_size=?,logic_size=?,physical_size=?,checksum=?,"
                    + "crc32_xor=? WHERE guid=? AND bucket_guid=?", this.mSize, this.mLogic, this.mPhysical,
                    this.mChecksum, this.mCrc, journal.getFileGuid(), journal.getBucketGuid() );
        }
    }

    private static void location( JournalItem item, FileChunkLocation location ) {
        require( item != null && item.getTargetGuid().equals( location.getGuid() )
                && location.getGuid().equals( item.getLocationGuid() )
                && location.getChunkGuid().equals( item.getChunkGuid() )
                && location.getVolumeGuid().equals( item.getVolumeGuid() )
                && location.getVolumeOffset() == item.getVolumeOffset()
                && location.getLengthBytes() == item.getLengthBytes()
                && Objects.equals( location.getObjectKey(), item.getObjectKey() ) );
    }

    private static final class Evidence {
        private final Map<GUID, JournalItem> mChunks = new HashMap<>();
        private final Map<GUID, JournalItem> mLocations = new HashMap<>();
        private final Map<GUID, JournalItem> mData = new HashMap<>();
        private JournalItem mNode;
        private boolean mCleanup;

        Evidence( FileMasterManipulator store, Journal journal ) {
            int ordinal = 0;
            for ( var item : store.getJournalItemManipulator().listByJournalGuid( journal.getGuid() ) ) {
                require( journal.getBucketGuid().equals( item.getBucketGuid() ) && item.getOrdinalNo() == ordinal++
                        && this.mNode == null && (journal.getJournalStatus() != JournalStatus.COMMITTING
                        || item.getItemStatus() == JournalItemStatus.APPLIED) );
                switch ( item.getItemType() ) {
                    case FILE_NODE:
                        require( journal.getFileGuid().equals( item.getFileGuid() )
                                && journal.getFileGuid().equals( item.getTargetGuid() ) );
                        this.mNode = item;
                        break;
                    case CLEANUP:
                        require( journal.getFileGuid().equals( item.getFileGuid() ) );
                        this.mCleanup = true;
                        break;
                    case CHUNK:
                        require( journal.getFileGuid().equals( item.getFileGuid() )
                                && item.getTargetGuid().equals( item.getChunkGuid() )
                                && this.mChunks.put( item.getChunkGuid(), item ) == null );
                        break;
                    case LOCATION:
                        require( this.mLocations.put( item.getLocationGuid(), item ) == null );
                        break;
                    case OBJECT:
                    case VOLUME_EXTENT:
                        require( this.mData.put( item.getLocationGuid(), item ) == null );
                        break;
                    default:
                        throw new IllegalStateException( "Unsupported journal item." );
                }
            }
        }

        void match( FileChunk chunk, FileChunkLocation location ) {
            JournalItem receipt = this.mChunks.remove( chunk.getGuid() );
            require( receipt != null && JournalPayloads.chunk( chunk ).equals( receipt.getNewPayload() ) );
            if ( location != null ) {
                JournalItem data = this.mData.remove( location.getGuid() );
                location( data, location );
                location( this.mLocations.remove( location.getGuid() ), location );
                require( data.getItemStatus() == JournalItemStatus.APPLIED
                        && (data.getItemType() == JournalItemType.OBJECT)
                        == (location.getLocationType() == FileChunkLocationType.VOLUME_DIRECT_OBJECT) );
            }
        }

        boolean empty() {
            return this.mChunks.isEmpty() && this.mData.isEmpty() && this.mLocations.isEmpty();
        }
    }

    private void checkLatest( Journal journal ) {
        boolean newer = this.mStore.compositionTransaction( tx -> tx.first(
                "SELECT 1 FROM hydra_uofs_journal WHERE file_guid=? AND id>? LIMIT 1", r -> 1,
                journal.getFileGuid(), journal.getId() ) != null );
        require( !newer );
    }

    private void verifyMedia( FileChunkLocation location ) throws IOException {
        long bytes = location.getLengthBytes();
        if ( location.getLocationType() == FileChunkLocationType.VOLUME_DIRECT_OBJECT ) {
            var volume = this.mVolumes.loadVolume( location.getVolumeGuid() );
            var root = Paths.get( volume.getObjectRoot() ).toAbsolutePath().normalize();
            var path = root.resolve( location.getObjectKey() ).normalize();
            require( path.startsWith( root ) && location.getObjectOffset() == 0 );
            if ( Files.size( path ) != bytes ) {
                throw new IOException( "Direct object length mismatch: " + location.getGuid() );
            }
        }
        require( bytes > 0 && this.mData.read( location, bytes - 1, 1, OutputStream.nullOutputStream() ) == 1 );
    }

    private void finish( CompositionScope tx, Journal journal, boolean commit ) {
        if ( !commit ) {
            tx.update( "UPDATE hydra_uofs_journal_item SET item_status='ROLLED_BACK' WHERE journal_guid=?",
                    journal.getGuid() );
        }
        String status;
        if ( commit ) {
            status = "COMMITTED";
        }
        else {
            status = "ABORTED";
        }
        tx.requireOne( "UPDATE hydra_uofs_journal SET journal_status=?,commit_time=IF(?,NOW(),NULL),error_message=NULL "
                + "WHERE guid=? AND file_guid=? AND bucket_guid=? AND journal_status=?",
                status, commit, journal.getGuid(), journal.getFileGuid(),
                journal.getBucketGuid(), journal.getJournalStatus().name() );
    }

    public void verifyCommit( Journal journal ) throws IOException {
        this.checkLatest( journal );
        Evidence items = new Evidence( this.mStore, journal );
        require( items.mNode != null );
        Image after = new Image( journal, items.mNode.getNewPayload() );
        var file = this.mStore.getFileManipulator().getFileNodeByGuid( journal.getFileGuid() );
        var chunks = this.mFat.fetchChunks( journal.getFileGuid() );
        if ( journal.getJournalType() == JournalType.DELETE ) {
            require( chunks.isEmpty() && (file == null || after.matches( file )) );
        }
        else {
            require( after.matches( file ) );
            long prefix;
            if ( journal.getJournalType() == JournalType.APPEND ) {
                prefix = new Image( journal, items.mNode.getOldPayload() ).mSize;
            }
            else {
                prefix = 0;
            }
            long offset = 0, checksum = 0, crc = 0;
            for ( var chunk : chunks ) {
                require( journal.getBucketGuid().equals( chunk.getBucketGuid() )
                        && chunk.getLogicalOffset() == offset && chunk.getValidSize() > 0 );
                var locations = this.mFat.fetchLocations( chunk.getGuid() );
                require( locations.size() == 1 );
                var location = locations.get( 0 );
                require( journal.getBucketGuid().equals( location.getBucketGuid() )
                        && location.getLengthBytes() == chunk.getValidSize() );
                if ( offset >= prefix ) {
                    items.match( chunk, location );
                    this.verifyMedia( location );
                }
                else {
                    require( chunk.getValidSize() <= prefix - offset );
                }
                offset = Math.addExact( offset, chunk.getValidSize() );
                checksum += chunk.getChecksum();
                crc ^= chunk.getCrc32();
            }
            require( offset == after.mSize && offset >= prefix && checksum == after.mChecksum && crc == after.mCrc );
        }
        require( items.empty() );
        this.mStore.compositionTransaction( tx -> {
            this.finish( tx, journal, true );
            return null;
        } );
    }

    public void rollback( Journal journal, JournalHandoff.Owner owner ) throws IOException {
        Evidence items = new Evidence( this.mStore, journal );
        boolean clean = items.empty() && !items.mCleanup && items.mNode == null;
        if ( journal.getJournalStatus() == JournalStatus.PREPARED || clean ) {
            require( clean );
            this.mStore.compositionTransaction( tx -> {
                this.finish( tx, journal, false );
                return null;
            } );
            return;
        }
        this.checkLatest( journal );
        // A CLEANUP may have destroyed the original bytes. Metadata alone cannot undo it.
        require( owner == JournalHandoff.Owner.LIVE && !items.mCleanup
                && journal.getJournalType() != JournalType.DELETE );
        String before = journal.getExtConfig();
        if ( before == null && items.mNode != null ) {
            before = items.mNode.getOldPayload();
        }
        Image old = new Image( journal, before );
        require( old.mSize == 0 || journal.getJournalType() == JournalType.APPEND );
        var file = this.mStore.getFileManipulator().getFileNodeByGuid( journal.getFileGuid() );
        var tail = new ArrayList<FileChunk>();
        var releases = new ArrayList<FileChunkLocation>();
        long offset = 0, checksum = 0, crc = 0;
        for ( var chunk : this.mFat.fetchChunks( journal.getFileGuid() ) ) {
            require( journal.getBucketGuid().equals( chunk.getBucketGuid() )
                    && chunk.getLogicalOffset() == offset && chunk.getValidSize() > 0 );
            var locations = this.mFat.fetchLocations( chunk.getGuid() );
            require( locations.size() <= 1 );
            FileChunkLocation location;
            if ( locations.isEmpty() ) {
                location = null;
            }
            else {
                location = locations.get( 0 );
            }
            if ( location != null ) {
                require( journal.getBucketGuid().equals( location.getBucketGuid() )
                        && location.getLengthBytes() == chunk.getValidSize() );
            }
            if ( offset < old.mSize ) {
                require( location != null && chunk.getValidSize() <= old.mSize - offset );
            }
            else {
                items.match( chunk, location );
                tail.add( chunk );
                if ( location != null ) {
                    releases.add( location );
                }
            }
            offset = Math.addExact( offset, chunk.getValidSize() );
            checksum += chunk.getChecksum();
            crc ^= chunk.getCrc32();
            if ( offset == old.mSize ) {
                require( checksum == old.mChecksum && crc == old.mCrc );
            }
        }
        require( offset >= old.mSize && (old.matches( file ) || (file != null && file.getDefinitionSize() == offset
                && file.getChecksum() == checksum && file.getCrc32Xor() == crc)) );
        for ( var receipt : items.mChunks.values() ) {
            require( receipt.getItemStatus() == JournalItemStatus.PREPARED && !this.mFat.existsChunk( receipt.getChunkGuid() ) );
        }
        for ( var receipt : items.mLocations.values() ) {
            var data = items.mData.get( receipt.getLocationGuid() );
            require( !this.mFat.existsLocation( receipt.getLocationGuid() ) && data != null );
            // A durable location cannot vanish without an atomic capacity release receipt.
            if ( receipt.getItemStatus() == JournalItemStatus.APPLIED ) {
                require( data.getItemStatus() == JournalItemStatus.ROLLED_BACK );
            }
        }
        for ( var receipt : items.mData.values() ) {
            require( !this.mFat.existsLocation( receipt.getLocationGuid() ) );
            if ( receipt.getItemType() == JournalItemType.OBJECT ) {
                var volume = this.mVolumes.loadVolume( receipt.getVolumeGuid() );
                var root = Paths.get( volume.getObjectRoot() ).toAbsolutePath().normalize();
                var path = root.resolve( receipt.getObjectKey() ).normalize();
                require( path.startsWith( root ) && Files.isDirectory( root ) && Files.notExists( path ) );
            }
        }
        // Keep chunks until all releases are durable. Direct locations are debited once by their owner.
        for ( var location : releases ) {
            if ( location.getLocationType() == FileChunkLocationType.VOLUME_DIRECT_OBJECT ) {
                require( this.mVolumes instanceof UniformVolumeManager );
                ( (UniformVolumeManager) this.mVolumes ).capacity( this.mStore ).release( location, journal.getGuid() );
            }
            else {
                this.mVolumes.release( location );
            }
        }
        this.mStore.compositionTransaction( tx -> {
            require( JournalHandoff.owner( tx, journal ) == JournalHandoff.Owner.LIVE );
            for ( var location : releases ) {
                if ( location.getLocationType() == FileChunkLocationType.VOLUME_BLOCK_EXTENT ) {
                    tx.requireOne( "DELETE FROM hydra_uofs_fat_chunk_location WHERE guid=? AND chunk_guid=? AND bucket_guid=?",
                            location.getGuid(), location.getChunkGuid(), journal.getBucketGuid() );
                }
            }
            for ( var chunk : tail ) {
                tx.requireOne( "DELETE FROM hydra_uofs_fat_chunk WHERE guid=? AND bucket_guid=? AND file_guid=? "
                        + "AND NOT EXISTS (SELECT 1 FROM hydra_uofs_fat_chunk_location WHERE chunk_guid=?)",
                        chunk.getGuid(), journal.getBucketGuid(), journal.getFileGuid(), chunk.getGuid() );
            }
            old.restore( tx, journal );
            this.finish( tx, journal, false );
            return null;
        } );
    }
}
