package com.pinecone.hydra.storage.file.external;

import com.pinecone.hydra.storage.file.UofsPublication;
import com.pinecone.hydra.storage.file.entity.FileTreeNode;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

public class GenericNativeExternalFolder extends ArchNativeExternalFileObject implements ExternalFolder {

    public GenericNativeExternalFolder( File file ){
        super( file );
    }

    public GenericNativeExternalFolder( File file, ResolvedStorageContext context ) {
        super( file );
        this.mContext = context;
    }

    @Override
    public String[] list() {
        return this.mNativeFile.list( ( dir, name ) -> !UofsPublication.hidden( new File( dir, name ) ) );
    }

    @Override
    public File[] listFiles() {
        return this.mNativeFile.listFiles( file -> !UofsPublication.hidden( file ) );
    }

    @Override
    public List<FileTreeNode> listItem() {
        ArrayList<FileTreeNode> fileTreeNodes = new ArrayList<>();
        File[] files = this.listFiles();
        if ( files == null ) {
            throw new IllegalStateException( "Native folder enumeration failed." );
        }
        if ( files.length > 0 ) {
            for( int i = 0;i < files.length; ++i ){
                File file = files[i];
                if( file.isDirectory() ){
                    fileTreeNodes.add( new GenericNativeExternalFolder( file, this.mContext ) );
                }
                else {
                    fileTreeNodes.add( new GenericNativeExternalFile( file, this.mContext ) );
                }
            }
        }
        return fileTreeNodes;
    }

    @Override
    public boolean delete() {
        try {
            Files.walkFileTree( this.mNativeFile.toPath(), new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile( Path file, BasicFileAttributes attrs ) throws IOException {
                    GenericNativeExternalFile child = new GenericNativeExternalFile( file.toFile(), GenericNativeExternalFolder.this.mContext );
                    try ( var ignored = changing( child ) ) {
                        Files.deleteIfExists( file );
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory( Path dir, IOException exc ) throws IOException {
                    if ( exc != null ) {
                        throw exc;
                    }
                    Files.deleteIfExists( dir );
                    return FileVisitResult.CONTINUE;
                }
            } );
        }
        catch ( IOException e ) {
            return false;
        }
        return true;
    }

}
