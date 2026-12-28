package com.walnut.odin.proc.client.transport.grpc;

import com.pinecone.hydra.grpc.client.GrpcClientConfig;

import java.util.Map;

/** The numeric client identity belongs to the host, not to an individual stream. */
public final class GrpcRemoteProcessClientConfig extends GrpcClientConfig {

    public final long mnClientId;
    public final long mnHandshakeTimeoutMillis;
    public final long mnJoinTimeoutMillis;
    public final long mnReconnectDelayMillis;
    public final long mnMaxReconnectDelayMillis;

    public GrpcRemoteProcessClientConfig( long nClientId, Map<String, Object> config ) {
        super( config, null );
        this.mnClientId                = nClientId;
        this.mnHandshakeTimeoutMillis  = this.optLong( "handshakeTimeoutMillis", 15000L );
        this.mnJoinTimeoutMillis       = this.optLong( "joinTimeoutMillis", 15000L );
        this.mnReconnectDelayMillis    = this.optLong( "reconnectDelayMillis", 500L );
        this.mnMaxReconnectDelayMillis = this.optLong( "maxReconnectDelayMillis", 30000L );
        if ( nClientId <= 0 || this.getPort() <= 0 || this.getPort() > 65535 || this.getHost().isBlank() ) {
            throw new IllegalArgumentException( "Invalid gRPC client identity or endpoint." );
        }
        if ( this.mnHandshakeTimeoutMillis <= 0 || this.mnJoinTimeoutMillis <= 0 || this.getHeartbeatIntervalMillis() <= 0
                || this.mnReconnectDelayMillis <= 0 || this.mnMaxReconnectDelayMillis < this.mnReconnectDelayMillis ) {
            throw new IllegalArgumentException( "Invalid gRPC control timing." );
        }
    }
}
