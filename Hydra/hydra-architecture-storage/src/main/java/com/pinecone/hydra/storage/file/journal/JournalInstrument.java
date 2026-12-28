package com.pinecone.hydra.storage.file.journal;

import com.pinecone.framework.system.regime.Instrument;
import com.pinecone.framework.util.id.GUID;

import java.util.List;

public interface JournalInstrument extends Instrument {
    Journal begin( JournalType type, GUID fileGuid, String path );

    /** Optional durable before image for operation types which change live data. */
    default Journal begin( JournalType type, GUID fileGuid, String path, String before ) {
        return this.begin( type, fileGuid, path );
    }

    void markWriting( GUID journalGuid );

    void markCommitting( GUID journalGuid );

    void commit( GUID journalGuid );

    void abort( GUID journalGuid, String errorMessage );

    void fail( GUID journalGuid, String errorMessage );

    JournalItem addItem( GUID journalGuid, JournalItemType itemType, GUID targetGuid, int ordinalNo );

    JournalItem addItem( GUID journalGuid, JournalItem item );

    void markItemApplied( GUID itemGuid );

    void markItemRolledBack( GUID itemGuid );

    List<Journal> listRecoverable();
}
