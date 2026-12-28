package com.pinecone.hydra.storage.file.transfer;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.file.UofsPublication;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.file.entity.FileNode;
import com.pinecone.hydra.storage.file.entity.Folder;
import com.pinecone.hydra.storage.file.external.ExternalFile;
import com.pinecone.hydra.storage.file.external.ExternalFileObject;
import com.pinecone.hydra.storage.file.external.ExternalFolder;
import com.pinecone.hydra.storage.file.remove.ParentPruneMode;
import com.pinecone.hydra.storage.file.remove.ParentPruning;
import com.pinecone.hydra.storage.file.external.NativeFileIdentity;
import com.pinecone.hydra.storage.volume.VolumeManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

/** Execution-local evidence. Never reconstruct a deletion authorization from a path in the ledger. */
final class TransferEntry extends GenericUofsTransferItem {
    private String mSource;
    private String mPrevious;
    private String mPublished;
    private byte[] mDigest;

    private static Path nativePath( ElementNode node ) {
        if ( node instanceof ExternalFile ) {
            return ( (ExternalFile) node ).getNativeFile().toPath();
        }
        if ( node instanceof ExternalFolder ) {
            return ( (ExternalFolder) node ).getNativeFile().toPath();
        }
        return null;
    }

    static Path external( ElementNode node ) throws IOException {
        Path path = nativePath( node );
        if ( path == null ) {
            return null;
        }
        return path.toFile().getCanonicalFile().toPath();
    }

    private static String stamp( ElementNode node, boolean requireKey ) throws IOException {
        if ( node == null ) {
            return null;
        }
        if ( node instanceof ExternalFileObject ) {
            Path path = nativePath( node );
            if ( path == null ) {
                throw new IOException( "Unsupported external object." );
            }
            if ( Files.notExists( path, LinkOption.NOFOLLOW_LINKS ) ) {
                return null;
            }
            BasicFileAttributes attrs = Files.readAttributes( path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS );
            if ( node instanceof ExternalFile ) {
                String key = UofsPublication.nativeStamp( (ExternalFile) node );
                if ( requireKey && NativeFileIdentity.isWeak( key ) ) {
                    throw new IOException( "Cannot establish a stable file identity." );
                }
                return key;
            }
            String key = NativeFileIdentity.physicalKey( path, true );
            if ( attrs.isSymbolicLink() || attrs.isOther() || requireKey && key == null ) {
                throw new IOException( "Cannot establish a stable mount identity." );
            }
            return "directory:" + external( node ) + ":" + key;
        }
        if ( node instanceof FileNode ) {
            FileNode file = (FileNode) node;
            return file.getGuid() + ":" + file.getDefinitionSize() + ":" + file.getUpdateTime() + ":"
                    + file.getChecksum() + ":" + file.getCrc32Xor() + ":" + file.getParityCheck();
        }
        if ( node instanceof Folder ) {
            return node.getGuid().toString();
        }
        throw new IOException( "Transfer requires a regular file or directory." );
    }

    void capture( KOMFileSystem fs, boolean overwrite ) throws IOException {
        this.checkGeneration( fs );
        ElementNode source = fs.queryElement( this.getSourcePath() );
        ElementNode target = fs.queryElement( this.getTargetPath() );
        this.mSource = stamp( source, false );
        this.mPrevious = stamp( target, false );
        if ( this.mSource == null || !( source instanceof ExternalFileObject ) && !Objects.equals( this.getSourceGuid(), source.getGuid() ) ) {
            throw new IOException( "Transfer source changed during preparation." );
        }
        if ( this.mPrevious != null && ( !overwrite || this.mSource.equals( this.mPrevious ) ) ) {
            throw new IOException( "Transfer target already exists or aliases the source." );
        }
        Path from = external( source );
        Path to = external( target );
        if ( from != null && to != null && ( to.startsWith( from ) || from.startsWith( to )
                || this.mPrevious != null && Files.isSameFile( from, to ) ) ) {
            throw new IOException( "Overlapping native paths." );
        }
    }

    private void checkGeneration( KOMFileSystem fs ) throws IOException {
        for ( GUID guid : new GUID[]{ this.getSourceBucketGuid(), this.getTargetBucketGuid() } ) {
            if ( guid != null ) {
                var bucket = fs.bucketInstrument().get( guid );
                if ( bucket == null || !"READY".equals( bucket.getStatus() ) ) {
                    throw new IOException( "Transfer bucket generation changed: " + guid );
                }
            }
        }
    }

    ElementNode source( KOMFileSystem fs, boolean cleanup ) throws IOException {
        this.checkGeneration( fs );
        ElementNode node = fs.queryElement( this.getSourcePath() );
        if ( !this.mSource.equals( stamp( node, cleanup ) ) ) {
            throw new IOException( "Transfer source identity changed: " + this.getSourcePath() );
        }
        return node;
    }

    ElementNode previous( KOMFileSystem fs ) throws IOException {
        this.checkGeneration( fs );
        ElementNode node = fs.queryElement( this.getTargetPath() );
        if ( !Objects.equals( this.mPrevious, stamp( node, this.mPrevious != null ) ) ) {
            throw new IOException( "Transfer target changed after planning: " + this.getTargetPath() );
        }
        return node;
    }

    void published( ElementNode node, byte[] digest ) throws IOException {
        this.mPublished = stamp( node, false );
        if ( this.mPublished == null ) {
            throw new IOException( "Missing published transfer target." );
        }
        this.setTargetGuid( node.getGuid() );
        this.mDigest = digest;
    }

    void checkPublished( KOMFileSystem fs ) throws IOException {
        this.checkGeneration( fs );
        if ( this.mPublished == null || !this.mPublished.equals( stamp( fs.queryElement( this.getTargetPath() ), true ) ) ) {
            throw new IOException( "Published transfer target changed: " + this.getTargetPath() );
        }
    }

    byte[] digest() {
        return this.mDigest;
    }

    void unlink( KOMFileSystem fs, VolumeManager volumes ) throws IOException {
        this.checkPublished( fs );
        ElementNode node = this.source( fs, true );
        if ( node instanceof FileNode ) {
            fs.removeRegularFile( this.getSourcePath(), this.getSourceGuid(), volumes );
        }
        else if ( node instanceof ExternalFile ) {
            if ( !UofsPublication.unlinkRegular( (ExternalFile) node, this.mSource ) ) {
                throw new IOException( "Unable to remove external source." );
            }
        }
        else {
            String path = this.getSourcePath().substring( 1 );
            if ( path.indexOf( '/' ) < 0 ) {
                throw new IOException( "Cannot remove a bucket root." );
            }
            ParentPruning exact = new ParentPruning( fs, ParentPruneMode.PRUNE_EMPTY );
            if ( node instanceof ExternalFolder ) {
                if ( fs.queryGUIDByPath( path ) != null ) {
                    throw new IOException( "Cannot remove a mount." );
                }
                exact.created( path, external( node ) );
            }
            else {
                exact.created( path, (Folder) node );
            }
            exact.finish();
        }
        if ( stamp( fs.queryElement( this.getSourcePath() ), false ) != null ) {
            throw new IOException( "Source still exists or directory is no longer empty: " + this.getSourcePath() );
        }
    }
}
