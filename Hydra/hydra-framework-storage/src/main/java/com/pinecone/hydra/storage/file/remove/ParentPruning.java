package com.pinecone.hydra.storage.file.remove;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.file.entity.Folder;
import com.pinecone.hydra.storage.file.external.ExternalFolder;
import com.pinecone.hydra.storage.file.external.NativeFileIdentity;
import com.pinecone.hydra.storage.file.remove.WindowsDirectory.Removal;
import com.pinecone.hydra.storage.file.source.CompositionScope;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.Lock;
import java.util.logging.Level;
import java.util.logging.Logger;

/** A request-local set of candidates. No traversal of siblings or directory contents. */
public final class ParentPruning {
    private static final Logger LOG = Logger.getLogger( ParentPruning.class.getName() );
    private static final Runnable IGNORE = () -> {
    };
    private final KOMFileSystem fs;
    private final ParentPruneMode mode;
    private final Map<String, Candidate> known = new HashMap<>();

    private static final class Candidate {
        final String path;
        final GUID guid;
        final GUID bucket;
        final Path nativePath;
        final Object identity;
        Candidate parent;
        boolean changed;

        Candidate( String path, Folder folder ) {
            this.path = path;
            this.guid = folder.getGuid();
            this.bucket = folder.getBucketGuid();
            this.nativePath = null;
            this.identity = null;
        }

        Candidate( String path, Path nativePath, Object identity ) {
            this.path = path;
            this.nativePath = nativePath;
            this.identity = identity;
            this.guid = null;
            this.bucket = null;
        }
    }

    public ParentPruning( KOMFileSystem fs, ParentPruneMode mode ) {
        this.fs = fs;
        this.mode = Objects.requireNonNull( mode );
    }

    private static String identity( Path path ) throws IOException {
        return NativeFileIdentity.physicalKey( path, true );
    }

    /** Capture identities before unlink. Mark a candidate only on actual removal. */
    public Runnable beforeUnlink( String target ) {
        if ( this.mode != ParentPruneMode.PRUNE_EMPTY ) {
            return IGNORE;
        }
        String path;
        if ( target.startsWith( "/" ) ) {
            path = target.substring( 1 );
        }
        else {
            path = target;
        }
        List<Candidate> pending = new ArrayList<>();
        Candidate first = null;
        Candidate last = null;
        try {
            for ( int i = path.lastIndexOf( '/' ); i > 0; i = path.lastIndexOf( '/' ) ) {
                path = path.substring( 0, i );
                if ( path.indexOf( '/' ) < 0 ) {
                    break;
                }
                Candidate cached = this.known.get( path );
                if ( cached != null ) {
                    if ( last != null && last.nativePath != null && !last.nativePath.getParent().equals( cached.nativePath ) ) {
                        return IGNORE;
                    }
                    if ( last == null ) {
                        first = cached;
                    }
                    else {
                        last.parent = cached;
                    }
                    break;
                }
                ElementNode node = this.fs.queryElement( path );
                Candidate next;
                if ( node instanceof ExternalFolder ) {
                    if ( this.fs.queryGUIDByPath( path ) != null ) {
                        break;
                    }
                    Path nativePath = ( (ExternalFolder) node ).getNativeFile().toPath().toAbsolutePath().normalize();
                    Object key = identity( nativePath );
                    if ( key == null || last != null && ( last.nativePath == null || !nativePath.equals( last.nativePath.getParent() ) ) ) {
                        return IGNORE;
                    }
                    next = new Candidate( path, nativePath, key );
                }
                else if ( node instanceof Folder && node.getBucketGuid() != null ) {
                    if ( last != null && last.nativePath != null ) {
                        break;
                    }
                    next = new Candidate( path, (Folder) node );
                }
                else {
                    break;
                }
                if ( first == null ) {
                    first = next;
                }
                if ( last != null ) {
                    last.parent = next;
                }
                pending.add( next );
                last = next;
            }
        }
        catch ( IOException | RuntimeException e ) {
            LOG.log( Level.FINE, "Cannot establish parent identity.", e );
            return IGNORE;
        }
        for ( Candidate entry : pending ) {
            this.known.put( entry.path, entry );
        }
        Candidate candidate = first;
        if ( candidate == null ) {
            return IGNORE;
        }
        return () -> candidate.changed = true;
    }

    /** Roll back only the exact folders created by this publication, never an ancestor. */
    public void created( String path, Folder folder ) {
        Candidate entry = new Candidate( path, folder );
        entry.changed = true;
        this.known.put( path, entry );
    }

    public void created( String path, Path nativePath ) throws IOException {
        Object key = identity( nativePath );
        if ( key != null ) {
            Candidate entry = new Candidate( path, nativePath, key );
            entry.changed = true;
            this.known.put( path, entry );
        }
    }

    /** Persist only the identities of directories this upload actually created. */
    public String rollbackProof( Path target ) {
        Map<Path, Object> byPath = new HashMap<>();
        this.known.values().forEach( entry -> byPath.put( entry.nativePath, entry.identity ) );
        StringBuilder result = new StringBuilder();
        for ( Path dir = target.getParent(); byPath.containsKey( dir ); dir = dir.getParent() ) {
            if ( result.length() > 0 ) {
                result.append( '.' );
            }
            result.append( stamp( byPath.get( dir ) ) );
        }
        return result.toString();
    }

    // The journal already binds the target path. Store one identity per created ancestor.
    private static String stamp( Object identity ) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
                identity.toString().getBytes( StandardCharsets.UTF_8 ) );
    }

    public void rollbackNative( String path, Path target, String proof ) throws IOException {
        Path dir = target.getParent();
        String parent;
        if ( path.startsWith( "/" ) ) {
            parent = path.substring( 1 );
        }
        else {
            parent = path;
        }
        for ( String expected : proof.split( "[.]" ) ) {
            int end = parent.lastIndexOf( '/' );
            if ( end <= 0 || dir == null ) {
                break;
            }
            parent = parent.substring( 0, end );
            if ( parent.indexOf( '/' ) < 0 ) {
                break;
            }
            if ( Files.notExists( dir, LinkOption.NOFOLLOW_LINKS ) ) {
                dir = dir.getParent();
                continue;
            }
            Object key = identity( dir );
            if ( key == null || !stamp( key ).equals( expected ) ) {
                break;
            }
            Candidate entry = new Candidate( parent, dir, key );
            entry.changed = true;
            this.known.put( parent, entry );
            dir = dir.getParent();
        }
        this.finish();
    }

    public void finish() {
        this.finish( null );
    }

    /** Only wait outside the namespace lock, and only for accepted directory removals. */
    public void finishLocked( Lock lock ) {
        List<Candidate> pending = new ArrayList<>();
        lock.lock();
        try {
            this.finish( pending );
        }
        finally {
            lock.unlock();
        }
        for ( long delay : new long[]{ 10, 30, 100 } ) {
            if ( pending.isEmpty() ) {
                return;
            }
            try {
                Thread.sleep( delay );
            }
            catch ( InterruptedException interrupted ) {
                Thread.currentThread().interrupt();
                break;
            }
            lock.lock();
            try {
                List<Candidate> retry = new ArrayList<>();
                for ( Candidate item : pending ) {
                    if ( !Files.notExists( item.nativePath, LinkOption.NOFOLLOW_LINKS ) ) {
                        retry.add( item );
                        continue;
                    }
                    for ( Candidate parent = item.parent; parent != null; parent = parent.parent ) {
                        if ( this.known.putIfAbsent( parent.path, parent ) != null ) {
                            break;
                        }
                        parent.changed = false;
                    }
                    if ( item.parent != null ) {
                        item.parent.changed = true;
                    }
                }
                this.finish( retry );
                pending = retry;
            }
            finally {
                lock.unlock();
            }
        }
        if ( !pending.isEmpty() ) {
            LOG.log( Level.WARNING, "Directory removal not yet visible: {0}", pending.size() );
        }
    }

    private void finish( List<Candidate> pending ) {
        List<Candidate> entries = new ArrayList<>( this.known.values() );
        entries.sort( Comparator.comparingInt( (Candidate item) -> item.path.length() ).reversed() );
        this.known.clear();
        for ( Candidate item : entries ) {
            if ( !item.changed ) {
                continue;
            }
            try {
                boolean removed;
                if ( item.nativePath == null ) {
                    removed = this.removeFolder( item );
                }
                else {
                    removed = this.removeNative( item, pending );
                }
                if ( removed && item.parent != null ) {
                    item.parent.changed = true;
                }
            }
            catch ( DirectoryNotEmptyException | NoSuchFileException ignored ) {
                // A live sibling or concurrent removal ends this chain.
            }
            catch ( IOException | RuntimeException e ) {
                LOG.log( Level.WARNING, "Parent pruning stopped after object removal.", e );
            }
        }
    }

    private boolean removeNative( Candidate item, List<Candidate> pending ) throws IOException {
        ElementNode current = this.fs.queryElement( item.path );
        if ( !( current instanceof ExternalFolder ) || this.fs.queryGUIDByPath( item.path ) != null
                || !item.nativePath.equals( ( (ExternalFolder) current ).getNativeFile().toPath().toAbsolutePath().normalize() )
                || !item.identity.equals( identity( item.nativePath ) ) ) {
            return false;
        }
        // Never call ExternalFolder.delete(): it recursively removes children.
        if ( WindowsDirectory.supports( item.nativePath ) ) {
            Removal result = WindowsDirectory.removeEmpty( item.nativePath, item.identity.toString() );
            if ( result == Removal.PENDING && pending != null ) {
                pending.add( item );
            }
            if ( result == Removal.FAILED || result == Removal.PENDING && pending == null ) {
                LOG.log( Level.FINE, "Native directory removal not confirmed: {0}", result );
            }
            return result == Removal.REMOVED;
        }
        try ( DirectoryStream<Path> stream = Files.newDirectoryStream( item.nativePath.getParent() ) ) {
            if ( !( stream instanceof SecureDirectoryStream ) ) {
                return false;
            }
            SecureDirectoryStream<Path> parent = (SecureDirectoryStream<Path>) stream;
            Path name = item.nativePath.getFileName();
            BasicFileAttributes attrs = parent.getFileAttributeView( name,
                    BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS ).readAttributes();
            if ( !attrs.isDirectory() || !item.identity.equals( Objects.toString( attrs.fileKey(), null ) ) ) {
                return false;
            }
            parent.deleteDirectory( name );
            return true;
        }
    }

    private boolean removeFolder( Candidate item ) {
        boolean removed = this.fs.getFileMasterManipulator().compositionTransaction( tx -> {
            GUID parent = null;
            if ( item.parent != null ) {
                parent = item.parent.guid;
            }
            return unlinkEmpty( tx, item.bucket, item.guid, parent, item.path );
        } );
        if ( removed ) {
            this.fs.invalidateFilePath( item.path, item.guid );
        }
        return removed;
    }

    static boolean unlinkEmpty( CompositionScope tx, GUID bucket, GUID folder, GUID parent, String path ) {
        if ( path.indexOf( '/' ) < 1 || tx.first(
                "SELECT id FROM hydra_uofs_folders WHERE guid=? AND bucket_guid=? AND BINARY name=? FOR UPDATE",
                row -> true, folder, bucket, path.substring( path.lastIndexOf( '/' ) + 1 ) ) == null ) {
            return false;
        }
        List<String> owners = tx.list( "SELECT parent_guid, linked_type, bucket_guid, tag_name, tag_guid "
                        + "FROM hydra_uofs_node_tree WHERE guid=? FOR UPDATE",
                row -> {
                    if ( "Owned".equals( row.getString( 2 ) ) && bucket.toString().equals( row.getString( 3 ) )
                            && row.getString( 4 ) == null && row.getString( 5 ) == null ) {
                        return row.getString( 1 );
                    }
                    return null;
                }, folder );
        if ( owners.size() != 1 || owners.get( 0 ) == null
                || parent != null && !owners.get( 0 ).equals( parent.toString() ) ) {
            return false;
        }
        if ( tx.first( "SELECT 1 FROM hydra_uofs_node_cache_path WHERE bucket_guid=? AND guid=? AND BINARY path=? FOR UPDATE",
                row -> true, bucket, folder, path ) == null ) {
            return false;
        }
        if ( tx.first( "SELECT 1 FROM hydra_uofs_node_tree WHERE parent_guid=? LIMIT 1 FOR UPDATE",
                row -> true, folder ) != null ) {
            return false;
        }
        tx.requireOne( "DELETE FROM hydra_uofs_node_tree WHERE guid=? AND parent_guid=? AND linked_type='Owned'",
                folder, owners.get( 0 ) );
        tx.requireOne( "DELETE FROM hydra_uofs_folders WHERE guid=? AND bucket_guid=?", folder, bucket );
        tx.requireOne( "DELETE FROM hydra_uofs_nodes WHERE guid=? AND bucket_guid=? "
                + "AND base_data_guid IS NULL AND node_meta_guid IS NULL", folder, bucket );
        tx.update( "DELETE FROM hydra_uofs_node_cache_path WHERE guid=? AND bucket_guid=?", folder, bucket );
        return true;
    }
}
