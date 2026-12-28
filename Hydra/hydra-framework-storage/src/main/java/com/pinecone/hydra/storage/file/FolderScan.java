package com.pinecone.hydra.storage.file;

import java.sql.ResultSet;
import java.sql.SQLException;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.file.entity.FileTreeNode;
import com.pinecone.hydra.storage.file.entity.GenericFileNode;
import com.pinecone.hydra.storage.file.entity.GenericFolder;
import com.pinecone.hydra.storage.file.external.ExternalFolder;
import com.pinecone.hydra.storage.file.external.GenericNativeExternalFile;
import com.pinecone.hydra.storage.file.external.GenericNativeExternalFolder;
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
import java.util.stream.Stream;

/** UOFS enumeration. Database row ids are scan positions, never logical name order. */
public final class FolderScan {
    public static final int MAX_PARENTS = 128;
    private static final int MAX_ROWS = 5000;

    private FolderScan() {
    }

    public static Stream<FileTreeNode> nativeChildren( ExternalFolder folder ) {
        return nativeNames( folder ).map( FolderScan::entry ).filter( java.util.Objects::nonNull );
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

    private static ElementNode project( ResultSet row, GUID bucket ) throws SQLException {
        ElementNode entry;
        if ( row.getString( 4 ) != null ) {
            entry = new GenericFolder();
            entry.setName( row.getString( 4 ) );
        }
        else {
            GenericFileNode file = new GenericFileNode();
            file.setDefinitionSize( row.getLong( 6 ) );
            file.setName( row.getString( 5 ) );
            Timestamp modified = row.getTimestamp( 8 );
            if ( modified != null ) {
                file.setUpdateTime( modified.toLocalDateTime() );
            }
            entry = file;
        }
        entry.setBucketGuid( bucket );
        entry.setGuid( GUIDs.GUID128( row.getString( 2 ) ) );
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
        String sql = "SELECT t.parent_guid,t.guid,t.linked_type,d.name,f.name,f.definition_size,t.bucket_guid,"
                + "COALESCE(f.update_time,f.create_time),t.id FROM hydra_uofs_node_tree t "
                + "JOIN hydra_uofs_nodes n ON n.guid=t.guid LEFT JOIN hydra_uofs_folders d ON d.guid=t.guid "
                + "LEFT JOIN hydra_uofs_files f ON f.guid=t.guid WHERE t.parent_guid=? AND t.id>? ORDER BY t.id LIMIT ?";
        Page page = new Page();
        List<GUID> special = fs.getFileMasterManipulator().compositionTransaction( tx -> tx.list( sql, row -> {
            page.mnLastId = row.getLong( 9 );
            page.mnRows++;
            if ( "Owned".equals( row.getString( 3 ) ) && bucket.toString().equals( row.getString( 7 ) )
                    && ( row.getString( 4 ) == null ) != ( row.getString( 5 ) == null ) ) {
                page.mNodes.add( project( row, bucket ) );
                return null;
            }
            return GUIDs.GUID128( row.getString( 2 ) );
        }, parent, after, size ) );
        for ( GUID id : special ) {
            if ( id != null ) {
                page.mnHydrated++;
                FileTreeNode node = fs.get( id );
                if ( node == null ) {
                    throw new IllegalStateException( "Unresolved UOFS edge." );
                }
                page.mNodes.add( node );
            }
        }
        return page;
    }

    /** The result contains raw owned entries, including hidden directory markers. */
    public static Map<GUID, List<FileTreeNode>> children( KOMFileSystem fs, GUID bucket, List<GUID> parents ) {
        if ( parents.isEmpty() || parents.size() > MAX_PARENTS ) {
            throw new IllegalArgumentException( "Invalid parent batch size." );
        }
        String sql = "SELECT t.parent_guid,t.guid,t.linked_type,d.name,f.name,f.definition_size,t.bucket_guid, "
                + "COALESCE(f.update_time,f.create_time) "
                + "FROM hydra_uofs_node_tree t LEFT JOIN hydra_uofs_folders d ON d.guid=t.guid "
                + "LEFT JOIN hydra_uofs_files f ON f.guid=t.guid WHERE t.parent_guid IN ("
                + String.join( ",", Collections.nCopies( parents.size(), "?" ) ) + ") LIMIT " + ( MAX_ROWS + 1 );
        Map<GUID, List<FileTreeNode>> result = new HashMap<>();
        for ( GUID id : parents ) {
            result.put( id, new ArrayList<>() );
        }
        int rows = fs.getFileMasterManipulator().compositionTransaction( tx -> tx.list( sql, row -> {
            GUID parent = GUIDs.GUID128( row.getString( 1 ) );
            List<FileTreeNode> entries = result.get( parent );
            if ( entries == null ) {
                return false;
            }
            if ( !"Owned".equals( row.getString( 3 ) ) || !bucket.toString().equals( row.getString( 7 ) )
                    || ( row.getString( 4 ) == null ) == ( row.getString( 5 ) == null ) ) {
                result.remove( parent );
                return false;
            }
            entries.add( project( row, bucket ) );
            return true;
        }, parents.toArray() ).size() );
        if ( rows > MAX_ROWS ) {
            return Collections.emptyMap();
        }
        return result;
    }
}
