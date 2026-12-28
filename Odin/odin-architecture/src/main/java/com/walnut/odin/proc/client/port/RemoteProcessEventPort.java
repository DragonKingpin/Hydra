package com.walnut.odin.proc.client.port;

import com.walnut.odin.proc.entity.RemoteTerminationReport;

@FunctionalInterface
public interface RemoteProcessEventPort {

    void reportProcessTerminated( long nClientId, RemoteTerminationReport report );
}
