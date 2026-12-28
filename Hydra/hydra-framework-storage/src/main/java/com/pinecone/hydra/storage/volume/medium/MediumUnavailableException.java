package com.pinecone.hydra.storage.volume.medium;

import java.io.IOException;

/** No proof of absence is possible while the backing medium is unverified. */
public final class MediumUnavailableException extends IOException {
    public MediumUnavailableException( String message, IOException cause ) {
        super( message, cause );
    }

    public static boolean causedByMedium( Throwable failure ) {
        for ( Throwable cause = failure; cause != null; cause = cause.getCause() ) {
            if ( cause instanceof MediumUnavailableException ) {
                return true;
            }
        }
        return false;
    }
}
