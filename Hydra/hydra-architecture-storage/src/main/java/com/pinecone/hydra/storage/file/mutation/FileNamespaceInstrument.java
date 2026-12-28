package com.pinecone.hydra.storage.file.mutation;

import com.pinecone.framework.system.regime.Instrument;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.entity.ExternalSymbolic;
import com.pinecone.hydra.storage.transaction.StorageTransactionScope;

/** Ownership locks must be acquired in the transaction that writes the dependent metadata. */
public interface FileNamespaceInstrument extends Instrument {
    ExternalSymbolic getExternalMount( GUID mountGuid );

    /** Compare and replace the expected configuration while the caller holds the mount mutation lease. */
    void updateMountConfiguration( GUID mountGuid, String szExpected, String szConfig );

    boolean lockReadyFile( StorageTransactionScope scope, String szFileGuid );

    boolean lockReadyMount( StorageTransactionScope scope, String szMountGuid );
}
