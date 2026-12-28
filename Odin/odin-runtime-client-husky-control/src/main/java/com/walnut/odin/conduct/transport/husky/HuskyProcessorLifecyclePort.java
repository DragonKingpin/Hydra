package com.walnut.odin.conduct.transport.husky;

import com.pinecone.hydra.uma.DuplexAppointClient;
import com.walnut.odin.conduct.ProcessorLifecycleIface;
import com.walnut.odin.conduct.RegimentException;
import com.walnut.odin.conduct.entity.RegimentJoinRequest;
import com.walnut.odin.conduct.entity.RegimentJoinResponse;
import com.walnut.odin.conduct.port.ProcessorLifecyclePort;

import java.util.function.Supplier;

public final class HuskyProcessorLifecyclePort implements ProcessorLifecyclePort {

    private final Supplier<DuplexAppointClient> mClient;
    private DuplexAppointClient                 mBoundClient;
    private ProcessorLifecycleIface             mLifecycle;

    public HuskyProcessorLifecyclePort( Supplier<DuplexAppointClient> client ) {
        this.mClient = client;
    }

    @Override
    public synchronized RegimentJoinResponse joinRegiment( RegimentJoinRequest request ) throws RegimentException {
        try {
            DuplexAppointClient client = this.mClient.get();
            if ( client == null ) {
                throw new RegimentException( "Husky control session is not ready." );
            }
            if ( this.mBoundClient != client ) {
                client.compile( ProcessorLifecycleIface.class, false );
                this.mLifecycle = client.getIface( ProcessorLifecycleIface.class );
                this.mBoundClient = client;
            }
            return this.mLifecycle.joinRegiment( request );
        }
        catch ( RuntimeException e ) {
            throw new RegimentException( e );
        }
    }
}
