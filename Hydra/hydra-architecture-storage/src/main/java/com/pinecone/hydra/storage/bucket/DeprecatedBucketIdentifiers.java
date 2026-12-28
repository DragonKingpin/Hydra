package com.pinecone.hydra.storage.bucket;

import com.pinecone.hydra.storage.bucket.source.BucketManipulator;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/** Deployment-scoped migration only. Never infer an owner or rewrite an object key. */
@Deprecated(forRemoval = true)
public final class DeprecatedBucketIdentifiers {
    private static final Logger LOG = Logger.getLogger( DeprecatedBucketIdentifiers.class.getName() );
    private final Map<String, Mapping> mMappings = new HashMap<>();

    private static final class Mapping {
        final String mszOwner;
        final String mszName;
        final String mszOld;
        final String mszNew;
        final AtomicLong mHits = new AtomicLong();

        Mapping( Map<?, ?> row ) {
            this.mszOwner = field( row, "userIdentifier" );
            this.mszName = field( row, "bucketName" );
            this.mszOld = field( row, "previous" );
            this.mszNew = BucketIdentifiers.requireStandard( field( row, "current" ) );
            if ( !this.mszOld.matches( "[a-z0-9][a-z0-9_-]{1,126}[a-z0-9]" ) || !this.mszOld.contains( "_" ) ) {
                throw new IllegalArgumentException( "storage.uofs.deprecatedBucketIdentifiers.previous is invalid." );
            }
        }

        void checkOwner( Bucket bucket ) {
            if ( !this.mszOwner.equals( bucket.getUserIdentifier() ) || !this.mszName.equals( bucket.getBucketName() ) ) {
                throw new IllegalStateException( "Reserved migration identifier belongs to another bucket." );
            }
        }

        private static String field( Map<?, ?> row, String key ) {
            Object value = row.get( key );
            if ( !( value instanceof String ) || value.toString().isBlank() || !value.equals( value.toString().trim() ) ) {
                throw new IllegalArgumentException( "Invalid storage.uofs.deprecatedBucketIdentifiers." + key );
            }
            return value.toString();
        }
    }

    public DeprecatedBucketIdentifiers( Object entries ) {
        if ( !( entries instanceof List ) ) {
            throw new IllegalArgumentException( "storage.uofs.deprecatedBucketIdentifiers requires a list." );
        }
        for ( Object item : (List<?>) entries ) {
            if ( !( item instanceof Map ) ) {
                throw new IllegalArgumentException( "Invalid storage.uofs.deprecatedBucketIdentifiers entry." );
            }
            Mapping pair = new Mapping( (Map<?, ?>) item );
            if ( this.mMappings.putIfAbsent( pair.mszOld, pair ) != null || this.mMappings.putIfAbsent( pair.mszNew, pair ) != null ) {
                throw new IllegalArgumentException( "Overlapping storage.uofs.deprecatedBucketIdentifiers." );
            }
        }
    }

    void check( Bucket bucket ) {
        Mapping pair = this.mapping( bucket.getBucketIdentifier() );
        if ( pair != null ) {
            pair.checkOwner( bucket );
        }
    }

    private Mapping mapping( String identifier ) {
        if ( identifier == null ) {
            return null;
        }
        return this.mMappings.get( identifier.toLowerCase( Locale.ROOT ) );
    }

    Bucket lookup( BucketManipulator source, String identifier ) {
        Bucket bucket = source.getByBucketIdentifier( identifier );
        Mapping pair = this.mapping( identifier );
        if ( pair == null ) {
            return bucket;
        }
        boolean old = pair.mszOld.equalsIgnoreCase( identifier );
        if ( bucket == null ) {
            String alternate;
            if ( old ) {
                alternate = pair.mszNew;
            }
            else {
                alternate = pair.mszOld;
            }
            bucket = source.getByBucketIdentifier( alternate );
        }
        if ( bucket != null ) {
            pair.checkOwner( bucket );
            if ( old ) {
                long count = pair.mHits.incrementAndGet();
                if ( ( count & ( count - 1 ) ) == 0 ) {
                    LOG.warning( "Deprecated bucket identifier " + pair.mszOld + "; use " + pair.mszNew + "; hits=" + count );
                }
            }
        }
        return bucket;
    }
}
