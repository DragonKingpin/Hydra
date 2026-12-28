package com.walnut.redstone.ether.shuttle.http;

import com.walnut.redstone.ether.shuttle.config.ShuttleTimeoutConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.util.Timeout;

final class ShuttleRequestTimeouts {
    private ShuttleRequestTimeouts() {
    }

    static RequestConfig resolve( ShuttleTimeoutConfig config, HttpRequest request ) {
        long response = config.getResponseTimeoutMillis();
        // CopyObject and UploadPartCopy can be silent until the provider finishes reading the source.
        if ( request != null && "PUT".equals( request.getMethod() ) && request.containsHeader( "x-amz-copy-source" ) ) {
            response = Math.max( response, config.getCopyResponseTimeoutMillis() );
        }
        return RequestConfig.custom()
                .setConnectTimeout( Timeout.ofMilliseconds( config.getConnectTimeoutMillis() ) )
                .setConnectionRequestTimeout( Timeout.ofMilliseconds( config.getConnectionRequestTimeoutMillis() ) )
                .setResponseTimeout( Timeout.ofMilliseconds( response ) )
                .build();
    }
}
