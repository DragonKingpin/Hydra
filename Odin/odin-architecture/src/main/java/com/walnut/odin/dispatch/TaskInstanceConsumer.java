package com.walnut.odin.dispatch;

import com.pinecone.framework.system.prototype.Pinenut;

public interface TaskInstanceConsumer extends Pinenut {

    boolean tryConsume( TaskLaunchContext context ) throws TaskConsumeException;

    ConsumeCompromisedPolice compromisedPolice();

}
