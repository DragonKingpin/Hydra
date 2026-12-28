package com.pinecone.hydra.storage.file;

import java.util.Map;

/** Timeouts are expressed in database time; a pin never consumes a retry. */
public final class ReclaimPolicy {
    public static final ReclaimPolicy DEFAULT = new ReclaimPolicy( Map.of() );
    public final int mnIntervalSeconds;
    public final int mnBatchSize;
    public final int mnLeaseSeconds;
    public final int mnRetrySeconds;
    public final int mnMaxAttempts;
    public final int mnStagingHours;
    public final int mnSegmentHours;

    public ReclaimPolicy( Object config ) {
        if ( !( config instanceof Map ) ) {
            throw new IllegalArgumentException( "storage.uofs.reclaim must be an object." );
        }
        Map<?, ?> map = (Map<?, ?>) config;
        this.mnIntervalSeconds = positive( map, "intervalSeconds", 60, 86400 );
        this.mnBatchSize = positive( map, "batchSize", 64, 4096 );
        this.mnLeaseSeconds = positive( map, "leaseSeconds", 300, 86400 );
        this.mnRetrySeconds = positive( map, "retryIntervalSeconds", 60, 86400 );
        this.mnMaxAttempts = positive( map, "maxAttempts", 8, 1000 );
        this.mnStagingHours = positive( map, "stagingExpiryHours", 24, 87600 );
        this.mnSegmentHours = positive( map, "segmentExpiryHours", 1, 87600 );
    }

    private static int positive( Map<?, ?> config, String key, int fallback, int max ) {
        if ( !config.containsKey( key ) ) {
            return fallback;
        }
        try {
            int value = Integer.parseInt( String.valueOf( config.get( key ) ) );
            if ( value > 0 && value <= max ) {
                return value;
            }
        }
        catch ( NumberFormatException invalid ) {
            // Report the configuration path only.
        }
        throw new IllegalArgumentException( "storage.uofs.reclaim." + key + " must be in 1.." + max );
    }
}
