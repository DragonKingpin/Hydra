package com.pinecone.hydra.file.ibatis.transaction;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.hydra.storage.transaction.StorageExtension;
import com.pinecone.slime.jelly.source.ibatis.IbatisClient;

import org.apache.ibatis.session.SqlSession;

/** The provider registers its mapper once at bootstrap, never during a transaction. */
public final class IbatisStorageExtension<T extends Pinenut> implements StorageExtension<T> {
    private final Class<? extends T> mType;

    public IbatisStorageExtension( Class<? extends T> type ) {
        this.mType = type;
    }

    public static <T extends Pinenut> IbatisStorageExtension<T> require( StorageExtension<T> extension ) {
        if ( !( extension instanceof IbatisStorageExtension ) ) {
            throw new IllegalArgumentException( "Unsupported storage transaction participant." );
        }
        return (IbatisStorageExtension<T>) extension;
    }

    public void register( IbatisClient client ) {
        if ( !client.getConfiguration().hasMapper( this.mType ) ) {
            client.addMapper( this.mType );
        }
        if ( !client.getConfiguration().hasMapper( this.mType ) ) {
            throw new IllegalStateException( "Storage mapper is unavailable: " + this.mType.getName() );
        }
    }

    T bind( SqlSession session ) {
        return session.getMapper( this.mType );
    }
}
