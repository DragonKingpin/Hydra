package com.walnut.odin.conduct.port;

import com.walnut.odin.conduct.RegimentException;
import com.walnut.odin.conduct.entity.RegimentJoinRequest;
import com.walnut.odin.conduct.entity.RegimentJoinResponse;

@FunctionalInterface
public interface ProcessorLifecyclePort {

    RegimentJoinResponse joinRegiment( RegimentJoinRequest request ) throws RegimentException;
}
