package com.pinecone.hydra.storage.file.external;

import java.io.File;

public class GenericNativeExternalFile extends ArchNativeExternalFileObject implements ExternalFile {

    public GenericNativeExternalFile( File file ) {
        super( file );
    }

    public GenericNativeExternalFile( File file, ResolvedStorageContext context ) {
        super( file );
        this.mContext = context;
    }

    @Override
    public Number size() {
        return this.mNativeFile.length();
    }

}
