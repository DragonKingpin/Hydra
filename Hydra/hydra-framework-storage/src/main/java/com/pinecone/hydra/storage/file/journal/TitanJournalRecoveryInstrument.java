package com.pinecone.hydra.storage.file.journal;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.file.fat.FatChunkInstrument;
import com.pinecone.hydra.storage.file.fat.io.FatChunkStore;
import com.pinecone.hydra.storage.file.journal.recovery.JournalHandoff;
import com.pinecone.hydra.storage.file.journal.recovery.JournalHandoff.Owner;
import com.pinecone.hydra.storage.file.journal.recovery.JournalReplay;
import com.pinecone.hydra.storage.file.journal.source.JournalItemManipulator;
import com.pinecone.hydra.storage.file.journal.source.JournalManipulator;
import com.pinecone.hydra.storage.file.source.FileManipulator;
import com.pinecone.hydra.storage.file.source.FileMasterManipulator;
import com.pinecone.hydra.storage.volume.VolumeManager;
import com.pinecone.ulf.util.guid.GUIDs;

import java.io.IOException;
import java.util.logging.Logger;

/** Recovery is exclusive to storage boot. A client attaching to UOFS cannot infer writer death. */
public class TitanJournalRecoveryInstrument implements JournalRecoveryInstrument {
    private static final Logger LOG = Logger.getLogger( TitanJournalRecoveryInstrument.class.getName() );
    private final JournalInstrument mStandalone;
    private final FileMasterManipulator mStore;
    private final JournalReplay mReplay;

    public TitanJournalRecoveryInstrument( JournalInstrument journalInstrument ) {
        this.mStandalone = journalInstrument;
        this.mStore = null;
        this.mReplay = null;
    }

    /** Kept for clients without the transactional owner tables and volume service. */
    public TitanJournalRecoveryInstrument( JournalInstrument journalInstrument, JournalManipulator journals,
            JournalItemManipulator items, FatChunkInstrument fat, FatChunkStore chunks, FileManipulator files ) {
        this( journalInstrument );
    }

    public TitanJournalRecoveryInstrument( KOMFileSystem fs, VolumeManager volumes ) {
        this.mStandalone = null;
        this.mStore = fs.getFileMasterManipulator();
        this.mReplay = new JournalReplay( fs, volumes );
    }

    @Override
    public void recover() {
        if ( this.mStore == null ) {
            if ( !this.mStandalone.listRecoverable().isEmpty() ) {
                LOG.warning( "Pending UOFS journals deferred to storage host." );
            }
            return;
        }
        long last = this.mStore.compositionTransaction( tx -> tx.first(
                "SELECT COALESCE(MAX(id),0) FROM hydra_uofs_journal", r -> r.getLong( 1 ) ) );
        long cursor = 0;
        while ( cursor < last ) {
            long after = cursor;
            var ids = this.mStore.compositionTransaction( tx -> tx.list(
                    "SELECT guid FROM hydra_uofs_journal WHERE journal_status IN ('PREPARED','WRITING','COMMITTING') "
                    + "AND id>? AND id<=? AND journal_type<>'COMPOSE' ORDER BY id LIMIT 64",
                    r -> GUIDs.GUID128( r.getString( 1 ) ), after, last ) );
            if ( ids.isEmpty() ) {
                return;
            }
            for ( GUID id : ids ) {
                Journal journal = this.mStore.getJournalManipulator().get( id );
                this.recover( journal );
                cursor = journal.getId();
            }
        }
    }

    private void recover( Journal journal ) {
        try {
            Owner owner = this.mStore.compositionTransaction( tx -> {
                Owner current = JournalHandoff.owner( tx, journal );
                JournalHandoff.requireSettled( tx, journal.getFileGuid() );
                if ( journal.getJournalStatus() != JournalStatus.COMMITTING
                        && (current == Owner.RECLAIM || current == Owner.SEGMENT) ) {
                    JournalHandoff.hold( tx, journal, current );
                }
                return current;
            } );
            if ( owner == Owner.CONFLICT ) {
                throw new IllegalStateException( "Conflicting file ownership." );
            }
            if ( journal.getJournalStatus() == JournalStatus.COMMITTING ) {
                if ( journal.getJournalType() == JournalType.DELETE && owner == Owner.LIVE ) {
                    throw new IllegalStateException( "File still linked after interrupted data removal." );
                }
                this.mReplay.verifyCommit( journal );
            }
            else if ( owner == Owner.LIVE || owner == Owner.MISSING ) {
                this.mReplay.rollback( journal, owner );
            }
        }
        catch ( RuntimeException | IOException failure ) {
            // Keep the phase actionable on restart. Never turn a failed attempt into a terminal receipt.
            this.mStore.compositionTransaction( tx -> tx.update(
                    "UPDATE hydra_uofs_journal SET error_message=? WHERE guid=? AND journal_status=?",
                    "Storage recovery blocked: " + failure.getClass().getSimpleName(),
                    journal.getGuid(), journal.getJournalStatus().name() ) );
            throw new IllegalStateException( "Unresolved storage journal: " + journal.getGuid(), failure );
        }
    }
}
