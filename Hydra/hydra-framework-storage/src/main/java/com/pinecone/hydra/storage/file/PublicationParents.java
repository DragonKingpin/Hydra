package com.pinecone.hydra.storage.file;

import com.pinecone.hydra.storage.bucket.Bucket;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.file.entity.Folder;
import com.pinecone.hydra.storage.file.external.ExternalFile;
import com.pinecone.hydra.storage.file.remove.ParentPruneMode;
import com.pinecone.hydra.storage.file.remove.ParentPruning;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/** A staging write may materialize new ancestors, but must never roll back an existing directory. */
public final class PublicationParents implements AutoCloseable {
    private final KOMFileSystem fs;
    private final Bucket bucket;
    private final String target;
    private final String parent;
    private final Path nativeFile;
    private final ParentPruning created;
    private boolean committed;

    public PublicationParents( KOMFileSystem fs, Bucket bucket, String path ) {
        this.fs = fs;
        this.bucket = bucket;
        this.target = path;
        this.parent = path.substring( 0, path.lastIndexOf( '/' ) );
        this.created = new ParentPruning( fs, ParentPruneMode.PRUNE_EMPTY );
        this.nativeFile = this.nativePath();
    }

    private Path nativePath() {
        ElementNode node = this.fs.queryElement( this.target );
        if ( node instanceof ExternalFile ) {
            return ( (ExternalFile) node ).getNativeFile().toPath().toAbsolutePath().normalize();
        }
        return null;
    }

    /** Native staging must be a sibling of its destination. */
    public void stage() throws IOException {
        if ( this.nativeFile == null ) {
            return;
        }
        Deque<Path> missing = new ArrayDeque<>();
        Path p = this.nativeFile.getParent();
        String relative = this.parent;
        while ( p != null && Files.notExists( p, LinkOption.NOFOLLOW_LINKS ) ) {
            if ( relative.lastIndexOf( '/' ) <= 0 || this.fs.queryGUIDByPath( relative ) != null ) {
                throw new IOException( "Missing publication mount." );
            }
            missing.push( p );
            relative = relative.substring( 0, relative.lastIndexOf( '/' ) );
            p = p.getParent();
        }
        if ( p == null || !Files.isDirectory( p, LinkOption.NOFOLLOW_LINKS ) ) {
            throw new IOException( "Invalid publication parent." );
        }
        for ( Path directory : missing ) {
            relative += "/" + directory.getFileName();
            try {
                Files.createDirectory( directory );
                this.created.created( relative, directory );
            }
            catch ( FileAlreadyExistsException race ) {
                if ( !Files.isDirectory( directory, LinkOption.NOFOLLOW_LINKS ) ) {
                    throw race;
                }
            }
        }
    }

    public void materialize() throws IOException {
        Bucket current = this.fs.bucketInstrument().get( this.bucket.getGuid() );
        if ( current == null || !"READY".equals( current.getStatus() )
                || !Objects.equals( current.getVolumeGuid(), this.bucket.getVolumeGuid() )
                || !Objects.equals( this.nativeFile, this.nativePath() ) ) {
            throw new IOException( "Publication storage changed." );
        }
        if ( this.nativeFile == null ) {
            Folder folder = this.fs.affirmPublicationParent( this.parent, this.bucket.getGuid(), this.created::created );
            if ( folder == null || !this.bucket.getGuid().equals( folder.getBucketGuid() ) ) {
                throw new IOException( "Invalid publication parent." );
            }
        }
    }

    public String rollbackProof() {
        if ( this.nativeFile == null ) {
            return "";
        }
        return this.created.rollbackProof( this.nativeFile );
    }

    public void committed() {
        this.committed = true;
    }

    @Override
    public void close() {
        if ( !this.committed ) {
            this.created.finish();
        }
    }
}
