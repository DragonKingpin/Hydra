package com.pinecone.hydra.storage.file.external;

import com.pinecone.hydra.storage.file.remove.WindowsDirectory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

/** Physical keys survive our own writes. A content stamp is only a change detector. */
public final class NativeFileIdentity {
    private NativeFileIdentity() {
    }

    private static BasicFileAttributes attributes( Path path, boolean bDirectory ) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes( path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS );
        if ( attrs.isSymbolicLink() || attrs.isOther() || attrs.isDirectory() != bDirectory || attrs.isRegularFile() == bDirectory ) {
            throw new IOException( "Unexpected native object type." );
        }
        return attrs;
    }

    public static String physicalKey( Path path, boolean bDirectory ) throws IOException {
        BasicFileAttributes attrs = attributes( path, bDirectory );
        if ( WindowsDirectory.supports( path ) ) {
            return WindowsDirectory.physicalKey( path, bDirectory );
        }
        if ( attrs.fileKey() == null ) {
            return null;
        }
        return attrs.fileKey().toString();
    }

    public static String contentStamp( Path path ) throws IOException {
        BasicFileAttributes attrs = attributes( path, false );
        if ( WindowsDirectory.supports( path ) ) {
            String key = WindowsDirectory.identity( path, false );
            if ( key != null ) {
                return "ntfs:" + key;
            }
        }
        return attrs.fileKey() + ":" + attrs.size() + ":" + attrs.lastModifiedTime();
    }

    public static boolean isWeak( String szStamp ) {
        return szStamp == null || szStamp.startsWith( "null:" );
    }
}
