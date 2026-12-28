package com.pinecone.hydra.storage.volume.source;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.system.ko.driver.KOIMasterManipulator;

public interface VolumeMasterManipulator extends KOIMasterManipulator {
    default void retireVolume( GUID guid ) {
        throw new UnsupportedOperationException( "Atomic volume retirement unavailable." );
    }

    default void retirePhysical( GUID guid ) {
        throw new UnsupportedOperationException( "Atomic physical retirement unavailable." );
    }

    VolumeManipulator getVolumeManipulator();

    VolumePhysicalManipulator getPhysicalManipulator();

    VolumePhysicalSupportTraitManipulator getPhysicalSupportTraitManipulator();

    VolumeExtentManipulator getExtentManipulator();

    VolumeMountManipulator getMountManipulator();

    VolumeEventManipulator getEventManipulator();

    VolumeFreeIntentManipulator getFreeIntentManipulator();
}
