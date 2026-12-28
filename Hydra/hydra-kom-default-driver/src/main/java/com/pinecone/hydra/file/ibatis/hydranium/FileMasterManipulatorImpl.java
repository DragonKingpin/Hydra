package com.pinecone.hydra.file.ibatis.hydranium;

import com.pinecone.framework.system.construction.Structure;
import com.pinecone.hydra.file.ibatis.BucketMapper;
import com.pinecone.hydra.file.ibatis.ExternalSymbolicMapper;
import com.pinecone.hydra.file.ibatis.FileMapper;
import com.pinecone.hydra.file.ibatis.FolderMapper;
import com.pinecone.hydra.file.ibatis.SymbolicMapper;
import com.pinecone.hydra.file.ibatis.fat.FileChunkLocationMapper;
import com.pinecone.hydra.file.ibatis.fat.FileChunkMapper;
import com.pinecone.hydra.file.ibatis.journal.JournalItemMapper;
import com.pinecone.hydra.file.ibatis.journal.JournalMapper;
import com.pinecone.hydra.file.ibatis.transaction.IbatisStorageExtension;
import com.pinecone.hydra.file.ibatis.transaction.IbatisStorageScope;
import com.pinecone.hydra.storage.bucket.source.BucketManipulator;
import com.pinecone.hydra.storage.file.fat.source.FileChunkLocationManipulator;
import com.pinecone.hydra.storage.file.fat.source.FileChunkManipulator;
import com.pinecone.hydra.storage.file.journal.source.JournalItemManipulator;
import com.pinecone.hydra.storage.file.journal.source.JournalManipulator;
import com.pinecone.hydra.storage.file.source.ExternalSymbolicManipulator;
import com.pinecone.hydra.storage.file.source.FileChildManipulator;
import com.pinecone.hydra.storage.file.source.FileManipulator;
import com.pinecone.hydra.storage.file.source.FileMasterManipulator;
import com.pinecone.hydra.storage.file.source.FolderManipulator;
import com.pinecone.hydra.storage.file.source.SymbolicManipulator;
import com.pinecone.hydra.storage.transaction.StorageExtension;
import com.pinecone.hydra.storage.transaction.StorageTransaction;
import com.pinecone.hydra.system.ko.driver.KOIMappingDriver;
import com.pinecone.hydra.system.ko.driver.KOISkeletonMasterManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisClient;

import org.apache.ibatis.session.SqlSession;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.function.Function;
import javax.annotation.Resource;

@Component
public class FileMasterManipulatorImpl implements FileMasterManipulator {
    @Resource
    @Structure( type = FileMapper.class )
    FileManipulator fileManipulator;

    @Resource
    @Structure( type = FolderMapper.class )
    FolderManipulator folderManipulator;

    @Resource
    @Structure( type = FileChunkMapper.class )
    FileChunkManipulator fileChunkManipulator;

    @Resource
    @Structure( type = FileChunkLocationMapper.class )
    FileChunkLocationManipulator fileChunkLocationManipulator;

    @Resource
    @Structure( type = JournalMapper.class )
    JournalManipulator journalManipulator;

    @Resource
    @Structure( type = JournalItemMapper.class )
    JournalItemManipulator journalItemManipulator;

    @Resource
    @Structure( type = BucketMapper.class )
    BucketManipulator bucketManipulator;

    @Resource
    @Structure( type = SymbolicMapper.class )
    SymbolicManipulator symbolicManipulator;

    @Resource
    @Structure( type = ExternalSymbolicMapper.class )
    ExternalSymbolicManipulator externalSymbolicManipulator;

    @Resource( type = FileMasterTreeManipulatorImpl.class )
    KOISkeletonMasterManipulator skeletonMasterManipulator;

    private IbatisClient publicationClient;

    public FileMasterManipulatorImpl( KOIMappingDriver driver, IbatisClient client ) {
        this( driver );
        this.publicationClient = client;
    }

    @Override
    public <T> T bucketTransaction( Function<BucketManipulator, T> action ) {
        return this.publicationClient.transaction().required( scope -> action.apply( scope.mapper( BucketMapper.class ) ) );
    }

    @Override
    public <T> T fileTransaction( Function<FileManipulator, T> action ) {
        if ( this.publicationClient == null ) {
            return FileMasterManipulator.super.fileTransaction( action );
        }
        return this.publicationClient.transaction().required( scope -> action.apply( scope.mapper( FileMapper.class ) ) );
    }

    @Override
    public void registerStorageExtension( StorageExtension<?> extension ) {
        IbatisStorageExtension.require( extension ).register( this.publicationClient );
    }

    @Override
    public <T> T storageTransaction( StorageTransaction<T> action ) {
        // Publication checkpoints must survive a failure in a later IO phase.
        try ( SqlSession session = this.publicationClient.openSession( false ) ) {
            try {
                T result = action.execute( new IbatisStorageScope( session ) );
                session.commit( true );
                return result;
            }
            catch ( RuntimeException | Error failure ) {
                session.rollback( true );
                throw failure;
            }
        }
    }

    public FileMasterManipulatorImpl() {

    }

    public FileMasterManipulatorImpl( KOIMappingDriver driver ) {
        driver.autoConstruct( FileMasterManipulatorImpl.class, Map.of(), this );
        this.skeletonMasterManipulator = new FileMasterTreeManipulatorImpl( driver );
    }

    @Override
    public FileManipulator getFileManipulator() {
        return this.fileManipulator;
    }

    @Override
    public FolderManipulator getFolderManipulator() {
        return this.folderManipulator;
    }

    @Override
    public FileChunkManipulator getFileChunkManipulator() {
        return this.fileChunkManipulator;
    }

    @Override
    public FileChunkLocationManipulator getFileChunkLocationManipulator() {
        return this.fileChunkLocationManipulator;
    }

    @Override
    public FileChildManipulator getFileChildManipulator() {
        return (FileChildManipulator) ( (FileMasterTreeManipulatorImpl) this.skeletonMasterManipulator ).getTrieTreeManipulator();
    }

    @Override
    public JournalManipulator getJournalManipulator() {
        return this.journalManipulator;
    }

    @Override
    public JournalItemManipulator getJournalItemManipulator() {
        return this.journalItemManipulator;
    }

    @Override
    public BucketManipulator getBucketManipulator() {
        return this.bucketManipulator;
    }

    @Override
    public SymbolicManipulator getSymbolicManipulator() {
        return this.symbolicManipulator;
    }

    @Override
    public ExternalSymbolicManipulator getExternalSymbolicManipulator() {
        return this.externalSymbolicManipulator;
    }

    @Override
    public KOISkeletonMasterManipulator getSkeletonMasterManipulator() {
        return this.skeletonMasterManipulator;
    }
}
