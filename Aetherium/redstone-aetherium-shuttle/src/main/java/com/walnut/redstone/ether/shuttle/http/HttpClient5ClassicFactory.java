package com.walnut.redstone.ether.shuttle.http;

import com.pinecone.framework.system.prototype.Pinenut;
import com.walnut.redstone.ether.shuttle.config.ShuttleConfig;

import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.TimeValue;

public class HttpClient5ClassicFactory implements Pinenut {
    public CloseableHttpClient create( ShuttleConfig config ) {
        PoolingHttpClientConnectionManager connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnTotal( config.getPool().getMaxTotalConnections() )
                .setMaxConnPerRoute( config.getPool().getMaxConnectionsPerRoute() )
                .setConnectionTimeToLive( TimeValue.ofMilliseconds( config.getPool().getConnectionTimeToLiveMillis() ) )
                .build();

        RequestConfig requestConfig = ShuttleRequestTimeouts.resolve( config.getTimeout(), null );
        var builder = HttpClients.custom();
        if ( !config.getRetry().isEnabled() ) {
            builder.disableAutomaticRetries();
        }
        return builder
                .setConnectionManager( connectionManager )
                .setDefaultRequestConfig( requestConfig )
                .setUserAgent( config.getHttpClient().getUserAgent() )
                .evictIdleConnections( TimeValue.ofMilliseconds( config.getPool().getEvictIdleConnectionsMillis() ) )
                .build();
    }
}
