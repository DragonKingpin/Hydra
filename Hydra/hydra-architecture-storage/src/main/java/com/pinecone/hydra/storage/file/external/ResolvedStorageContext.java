package com.pinecone.hydra.storage.file.external;

import com.pinecone.hydra.storage.StorageRoot;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.framework.util.json.JSONMaptron;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.file.entity.ExternalSymbolic;

import java.nio.file.Path;
import java.util.UUID;

/** Binding captured at mount resolution. A missing or malformed declaration grants no trust. */
public final class ResolvedStorageContext {
    public final GUID mMountGuid;
    public final KOMFileSystem mFileSystem;
    public final Path mRoot;
    public final String mszEpoch;

    public ResolvedStorageContext( KOMFileSystem fs, ExternalSymbolic symbolic ) {
        this.mFileSystem = fs;
        this.mMountGuid = symbolic.getGuid();
        this.mRoot = StorageRoot.requireAbsolute( symbolic.getReparsedPoint(),
                "externalFile.localFilePath [" + this.mMountGuid + "]" ).normalize();
        this.mszEpoch = epoch( symbolic.getExtConfig() );
    }

    public static String epoch( String szConfig ) {
        if ( szConfig != null && !szConfig.isBlank() ) {
            try {
                JSONMaptron config = new JSONMaptron( szConfig );
                if ( StorageManagementMode.MANAGED.name().equals( config.optString( "managementMode" ) ) ) {
                    String epoch = config.optString( "managementEpoch" );
                    if ( UUID.fromString( epoch ).toString().equals( epoch ) ) {
                        return epoch;
                    }
                }
            }
            catch ( RuntimeException invalid ) {
                return null;
            }
        }
        return null;
    }

    public static String configure( String szConfig, StorageManagementMode mode ) {
        JSONMaptron config = new JSONMaptron();
        if ( szConfig != null && !szConfig.isBlank() ) {
            config = new JSONMaptron( szConfig );
        }
        config.put( "managementMode", mode.name() );
        config.put( "managementEpoch", UUID.randomUUID().toString() );
        return config.toString();
    }
}
