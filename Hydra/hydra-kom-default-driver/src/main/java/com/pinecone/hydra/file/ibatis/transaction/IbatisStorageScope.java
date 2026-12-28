package com.pinecone.hydra.file.ibatis.transaction;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.hydra.file.ibatis.FileMapper;
import com.pinecone.hydra.storage.file.source.FileManipulator;
import com.pinecone.hydra.storage.transaction.StorageExtension;
import com.pinecone.hydra.storage.transaction.StorageTransactionScope;
import com.pinecone.hydra.storage.transaction.source.BucketLifecycleManipulator;
import com.pinecone.hydra.storage.transaction.source.DirectCapacityManipulator;
import com.pinecone.hydra.storage.transaction.source.FatCompositionManipulator;
import com.pinecone.hydra.storage.transaction.source.FileCompositionManipulator;
import com.pinecone.hydra.storage.transaction.source.FileNamespaceManipulator;
import com.pinecone.hydra.storage.transaction.source.FileReclaimManipulator;
import com.pinecone.hydra.storage.transaction.source.JournalHandoffManipulator;
import com.pinecone.hydra.storage.transaction.source.JournalReplayManipulator;
import com.pinecone.hydra.storage.transaction.source.StorageRecoveryManipulator;
import org.apache.ibatis.session.SqlSession;

public final class IbatisStorageScope implements StorageTransactionScope {
    private final SqlSession mSession;

    public IbatisStorageScope( SqlSession session ) {
        this.mSession = session;
    }

    @Override
    public FileManipulator files() {
        return this.mSession.getMapper( FileMapper.class );
    }

    @Override
    public BucketLifecycleManipulator lifecycle() {
        return this.mSession.getMapper( BucketLifecycleMapper.class );
    }

    @Override
    public FatCompositionManipulator fat() {
        return this.mSession.getMapper( FatCompositionMapper.class );
    }

    @Override
    public FileCompositionManipulator composition() {
        return this.mSession.getMapper( FileCompositionMapper.class );
    }

    @Override
    public FileNamespaceManipulator namespace() {
        return this.mSession.getMapper( FileNamespaceMapper.class );
    }

    @Override
    public JournalReplayManipulator replay() {
        return this.mSession.getMapper( JournalReplayMapper.class );
    }

    @Override
    public JournalHandoffManipulator handoff() {
        return this.mSession.getMapper( JournalHandoffMapper.class );
    }

    @Override
    public FileReclaimManipulator reclaim() {
        return this.mSession.getMapper( FileReclaimMapper.class );
    }

    @Override
    public StorageRecoveryManipulator recovery() {
        return this.mSession.getMapper( StorageRecoveryMapper.class );
    }

    @Override
    public DirectCapacityManipulator capacity() {
        return this.mSession.getMapper( DirectCapacityMapper.class );
    }

    @Override
    public <T extends Pinenut> T extension( StorageExtension<T> extension ) {
        return IbatisStorageExtension.require( extension ).bind( this.mSession );
    }
}
