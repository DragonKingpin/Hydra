package com.pinecone.hydra.storage.file.source;

import java.util.function.Function;

import com.pinecone.hydra.storage.bucket.source.BucketManipulator;
import com.pinecone.hydra.storage.file.fat.source.FileChunkLocationManipulator;
import com.pinecone.hydra.storage.file.fat.source.FileChunkManipulator;
import com.pinecone.hydra.storage.file.journal.source.JournalItemManipulator;
import com.pinecone.hydra.storage.file.journal.source.JournalManipulator;
import com.pinecone.hydra.system.ko.driver.KOIMasterManipulator;

public interface FileMasterManipulator extends KOIMasterManipulator {

    FileManipulator                     getFileManipulator();

    default <T> T fileTransaction( Function<FileManipulator, T> action ) {
        throw new UnsupportedOperationException( "Transactional file publication is not available." );
    }

    default <T> T compositionTransaction( Function<CompositionScope, T> action ) {
        throw new UnsupportedOperationException( "Composition is unavailable." );
    }

    FolderManipulator                   getFolderManipulator();

    FileChunkManipulator                getFileChunkManipulator();

    FileChunkLocationManipulator        getFileChunkLocationManipulator();

    FileChildManipulator                getFileChildManipulator();

    JournalManipulator                  getJournalManipulator();

    JournalItemManipulator              getJournalItemManipulator();

    BucketManipulator                   getBucketManipulator();

    default <T> T bucketTransaction( Function<BucketManipulator, T> action ) {
        throw new UnsupportedOperationException( "Transactional bucket changes are unavailable." );
    }

    SymbolicManipulator                 getSymbolicManipulator();

    ExternalSymbolicManipulator         getExternalSymbolicManipulator();

}
