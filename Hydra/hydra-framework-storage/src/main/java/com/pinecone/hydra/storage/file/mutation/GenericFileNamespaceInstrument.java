package com.pinecone.hydra.storage.file.mutation;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.entity.ExternalSymbolic;
import com.pinecone.hydra.storage.file.source.FileMasterManipulator;
import com.pinecone.hydra.storage.transaction.StorageTransactionScope;

public final class GenericFileNamespaceInstrument implements FileNamespaceInstrument {
    private final FileMasterManipulator mStore;

    public GenericFileNamespaceInstrument( FileMasterManipulator store ) {
        this.mStore = store;
    }

    @Override
    public ExternalSymbolic getExternalMount( GUID mountGuid ) {
        return this.mStore.getExternalSymbolicManipulator().getSymbolicByGuid( mountGuid );
    }

    @Override
    public boolean lockReadyFile( StorageTransactionScope scope, String szFileGuid ) {
        return scope.namespace().lockReadyFile( szFileGuid ) != null;
    }

    @Override
    public boolean lockReadyMount( StorageTransactionScope scope, String szMountGuid ) {
        return scope.namespace().lockReadyMount( szMountGuid ) != null;
    }

    @Override
    public void updateMountConfiguration( GUID mountGuid, String szExpected, String szConfig ) {
        this.mStore.storageTransaction( tx -> {
            tx.requireOne( tx.namespace().updateMount( szConfig, mountGuid, szExpected ) );
            return null;
        } );
    }
}
