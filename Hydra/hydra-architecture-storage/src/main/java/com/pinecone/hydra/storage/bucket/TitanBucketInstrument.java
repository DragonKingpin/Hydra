package com.pinecone.hydra.storage.bucket;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.bucket.source.BucketManipulator;
import com.pinecone.hydra.storage.file.source.FileMasterManipulator;

import java.util.List;
import java.util.Objects;

@SuppressWarnings("removal")
public class TitanBucketInstrument implements BucketInstrument {
    protected final BucketManipulator bucketManipulator;

    private final DeprecatedBucketIdentifiers mAliases;
    private final FileMasterManipulator mStore;

    public TitanBucketInstrument( FileMasterManipulator store, DeprecatedBucketIdentifiers aliases ) {
        this( store.getBucketManipulator(), aliases, store );
    }

    public TitanBucketInstrument( BucketManipulator bucketManipulator ) {
        this( bucketManipulator, new DeprecatedBucketIdentifiers( List.of() ) );
    }

    public TitanBucketInstrument( BucketManipulator bucketManipulator, DeprecatedBucketIdentifiers aliases ) {
        this( bucketManipulator, aliases, null );
    }

    private TitanBucketInstrument( BucketManipulator bucketManipulator, DeprecatedBucketIdentifiers aliases, FileMasterManipulator store ) {
        this.mStore = store;
        this.mAliases = aliases;
        if ( bucketManipulator == null ) {
            throw new IllegalArgumentException( "bucketManipulator should not be null." );
        }
        this.bucketManipulator = bucketManipulator;
    }

    @Override
    public void insert( Bucket bucket ) {
        this.mAliases.check( bucket );
        if ( this.mStore == null ) {
            this.bucketManipulator.insert( bucket );
            return;
        }
        this.mStore.bucketTransaction( tx -> {
            this.lockVolume( tx, bucket.getVolumeGuid() );
            tx.insert( bucket );
            return null;
        } );
    }

    private void lockVolume( BucketManipulator tx, GUID volumeGuid ) {
        if ( volumeGuid == null || tx.lockBindableVolume( volumeGuid ) == null ) {
            throw new IllegalStateException( "Bucket volume is unavailable: " + volumeGuid );
        }
    }

    @Override
    public Bucket create( Bucket bucket ) {
        this.mAliases.check( bucket );
        if ( this.mStore == null ) {
            throw new UnsupportedOperationException( "Recreation requires a transactional file store." );
        }
        String user = bucket.getUserIdentifier();
        String name = bucket.getBucketName();
        Bucket previous = this.bucketManipulator.getByUserIdentifierAndBucket( user, name );
        return this.mStore.bucketTransaction( tx -> {
            this.lockVolume( tx, bucket.getVolumeGuid() );
            Bucket current = tx.getByUserIdentifierAndBucket( user, name );
            Bucket byId = this.mAliases.lookup( tx, bucket.getBucketIdentifier() );
            if ( byId != null && ( current == null || !current.getGuid().equals( byId.getGuid() ) ) ) {
                throw new IllegalArgumentException( "Bucket identifier is occupied." );
            }
            if ( current == null && previous == null ) {
                tx.insert( bucket );
            }
            else if ( BucketInstrument.accessible( current ) != null && byId != null
                    && Objects.equals( current.getVolumeGuid(), bucket.getVolumeGuid() )
                    && Objects.equals( current.getExtConfig(), bucket.getExtConfig() ) ) {
                return current;
            }
            else if ( previous == null || current == null || !"DELETED".equals( previous.getStatus() )
                    || !previous.getGuid().equals( current.getGuid() ) || previous.getGuid().equals( bucket.getGuid() )
                    || !"DELETED".equals( current.getStatus() ) || tx.recreate( current.getGuid(), bucket ) != 1 ) {
                throw new IllegalStateException( "Bucket is busy, already bound or no longer eligible for recreation." );
            }
            Bucket created = tx.get( bucket.getGuid() );
            if ( BucketInstrument.accessible( created ) == null ) {
                throw new IllegalStateException( "Bucket creation did not publish a ready generation." );
            }
            return created;
        } );
    }

    @Override
    public List<GenericBucket> listReady( int limit ) {
        return this.bucketManipulator.listReady( limit );
    }

    @Override
    public void update( Bucket bucket ) {
        this.mAliases.check( bucket );
        if ( this.mStore == null ) {
            this.bucketManipulator.update( bucket );
            return;
        }
        this.mStore.bucketTransaction( tx -> {
            this.lockVolume( tx, bucket.getVolumeGuid() );
            tx.update( bucket );
            return null;
        } );
    }

    @Override
    public void updateVolume( GUID guid, GUID volumeGuid ) {
        if ( this.mStore == null ) {
            this.bucketManipulator.updateVolume( guid, volumeGuid );
            return;
        }
        this.mStore.bucketTransaction( tx -> {
            this.lockVolume( tx, volumeGuid );
            tx.updateVolume( guid, volumeGuid );
            return null;
        } );
    }

    @Override
    public void updateStatus( GUID guid, String status ) {
        this.bucketManipulator.updateStatus( guid, status );
    }

    @Override
    public void remove( GUID guid ) {
        this.bucketManipulator.remove( guid );
    }

    @Override
    public Bucket get( GUID guid ) {
        return this.bucketManipulator.get( guid );
    }

    @Override
    @SuppressWarnings("removal")
    public Bucket getByBucketIdentifier( String bucketIdentifier ) {
        return BucketInstrument.accessible( this.mAliases.lookup( this.bucketManipulator, bucketIdentifier ) );
    }

    @Override
    public Bucket getByUserIdentifierAndBucket( String userIdentifier, String bucketName ) {
        return BucketInstrument.accessible( this.bucketManipulator.getByUserIdentifierAndBucket( userIdentifier, bucketName ) );
    }

    @Override
    public List<GenericBucket> listAll() {
        return this.bucketManipulator.listAll();
    }

    @Override
    public long count( String userIdentifier, String bucketName ) {
        return this.bucketManipulator.count( userIdentifier, bucketName, null );
    }

    @Override
    public long count( String userIdentifier, String bucketName, String bucketIdentifier ) {
        return this.bucketManipulator.count( userIdentifier, bucketName, bucketIdentifier );
    }

    @Override
    public long countByVolumeGuid( GUID volumeGuid ) {
        return this.bucketManipulator.countByVolumeGuid( volumeGuid );
    }

    @Override
    public List<GenericBucket> listByVolumeGuid( GUID volumeGuid, int offset, int limit ) {
        return this.bucketManipulator.listByVolumeGuid( volumeGuid, offset, limit );
    }

    @Override
    public List<GenericBucket> listPage( String userIdentifier, String bucketName, int offset, int limit ) {
        return this.bucketManipulator.listPage( userIdentifier, bucketName, null, offset, limit );
    }

    @Override
    public List<GenericBucket> listPage( String userIdentifier, String bucketName, String bucketIdentifier, int offset, int limit ) {
        return this.bucketManipulator.listPage( userIdentifier, bucketName, bucketIdentifier, offset, limit );
    }

    @Override
    public boolean existsNode( GUID bucketGuid ) {
        return this.bucketManipulator.existsNode( bucketGuid );
    }

    @Override
    public boolean existsChunk( GUID bucketGuid ) {
        return this.bucketManipulator.existsChunk( bucketGuid );
    }
}
