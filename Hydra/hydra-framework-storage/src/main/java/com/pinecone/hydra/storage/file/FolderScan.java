package com.pinecone.hydra.storage.file;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.file.entity.FileTreeNode;
import com.pinecone.hydra.storage.file.entity.GenericFileNode;
import com.pinecone.hydra.storage.file.entity.GenericFolder;
import com.pinecone.hydra.storage.file.external.ExternalFolder;
import com.pinecone.hydra.storage.file.external.GenericNativeExternalFile;
import com.pinecone.hydra.storage.file.external.GenericNativeExternalFolder;
import com.pinecone.hydra.storage.transaction.projection.FolderEntry;
import com.pinecone.ulf.util.guid.GUIDs;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/** UOFS enumeration. Database row ids are scan positions, never logical name order. */
public final class FolderScan {
    public static final int MAX_PARENTS = 128;
    private static final int MAX_ROWS = 5000;

    private FolderScan() {
    }

    public static Stream<FileTreeNode> nativeChildren( ExternalFolder folder ) {
        return nativeNames( folder ).map( FolderScan::entry ).filter( Objects::nonNull );
    }

    private static boolean ordinaryDirectory( Path path ) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes( path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS );
        return attrs.isDirectory() && !attrs.isOther() && !attrs.isSymbolicLink();
    }

    /** Names only: never stat every entry of an unmanaged directory. Caller closes the stream. */
    public static Stream<Path> nativeNames( ExternalFolder folder ) {
        try {
            Path path = folder.getNativeFile().toPath();
            if ( ordinaryDirectory( path ) ) {
                return Files.list( path );
            }
            return Stream.empty();
        }
        catch ( IOException failure ) {
            throw new UncheckedIOException( failure );
        }
    }

    public static FileTreeNode entry( Path path ) {
        try {
            BasicFileAttributes attrs = Files.readAttributes( path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS );
            if ( attrs.isSymbolicLink() || attrs.isOther() ) {
                return null;
            }
            if ( attrs.isDirectory() ) {
                return new GenericNativeExternalFolder( path.toFile() );
            }
            if ( attrs.isRegularFile() && !UofsPublication.hidden( path.toFile() ) ) {
                return new GenericNativeExternalFile( path.toFile() );
            }
            return null;
        }
        catch ( java.nio.file.NoSuchFileException removed ) {
            return null;
        }
        catch ( IOException ex ) {
            throw new UncheckedIOException( ex );
        }
    }

    private static ElementNode project( FolderEntry row, GUID bucket ) {
        ElementNode entry;
        if ( row.mszFolder != null ) {
            entry = new GenericFolder();
            entry.setName( row.mszFolder );
        }
        else {
            GenericFileNode file = new GenericFileNode();
            file.setDefinitionSize( Objects.requireNonNullElse( row.mnSize, 0L ) );
            file.setName( row.mszFile );
            Timestamp modified = row.mModified;
            if ( modified != null ) {
                file.setUpdateTime( modified.toLocalDateTime() );
            }
            entry = file;
        }
        entry.setBucketGuid( bucket );
        entry.setGuid( GUIDs.GUID128( row.mszGuid ) );
        return entry;
    }

    public static final class Page {
        public final List<FileTreeNode> mNodes = new ArrayList<>();
        public long mnLastId;
        public int mnRows;
        public int mnHydrated;
    }

    /** Seek a single sibling group in primary-key order. Only links require full KOM hydration. */
    public static Page page( KOMFileSystem fs, GUID bucket, GUID parent, long after, int size ) {
        if ( after < 0 || size < 1 || size > MAX_ROWS ) {
            throw new IllegalArgumentException( "Invalid UOFS scan window." );
        }
        Page page = new Page();
        List<GUID> special = new ArrayList<>();
        List<FolderEntry> rows = fs.getFileMasterManipulator().storageTransaction(
                tx -> tx.namespace().page( parent, after, size ) );
        for ( FolderEntry row : rows ) {
            page.mnLastId = row.mnId;
            page.mnRows++;
            if ( owned( row, bucket ) ) {
                page.mNodes.add( project( row, bucket ) );
            }
            else {
                special.add( GUIDs.GUID128( row.mszGuid ) );
            }
        }
        for ( GUID id : special ) {
            page.mnHydrated++;
            FileTreeNode node = fs.get( id );
            if ( node == null ) {
                throw new IllegalStateException( "Unresolved UOFS edge." );
            }
            page.mNodes.add( node );
        }
        return page;
    }

    private static boolean owned( FolderEntry row, GUID bucket ) {
        return "Owned".equals( row.mszLink ) && bucket.toString().equals( row.mszBucket )
                && ( row.mszFolder == null ) != ( row.mszFile == null );
    }

    /** The result contains raw owned entries, including hidden directory markers. */
    public static Map<GUID, List<FileTreeNode>> children( KOMFileSystem fs, GUID bucket, List<GUID> parents ) {
        if ( parents.isEmpty() || parents.size() > MAX_PARENTS ) {
            throw new IllegalArgumentException( "Invalid parent batch size." );
        }
        Map<GUID, List<FileTreeNode>> result = new HashMap<>();
        for ( GUID id : parents ) {
            result.put( id, new ArrayList<>() );
        }
        List<FolderEntry> rows = fs.getFileMasterManipulator().storageTransaction(
                tx -> tx.namespace().children( parents, MAX_ROWS + 1 ) );
        if ( rows.size() > MAX_ROWS ) {
            return Collections.emptyMap();
        }
        for ( FolderEntry row : rows ) {
            GUID parent = GUIDs.GUID128( row.mszParent );
            List<FileTreeNode> entries = result.get( parent );
            if ( entries != null && owned( row, bucket ) ) {
                entries.add( project( row, bucket ) );
            }
            else {
                result.remove( parent );
            }
        }
        return result;
    }
}
