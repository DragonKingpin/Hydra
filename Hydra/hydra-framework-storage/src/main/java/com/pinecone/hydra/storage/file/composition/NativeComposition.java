package com.pinecone.hydra.storage.file.composition;

import com.pinecone.hydra.storage.file.staging.StagingFileSegment;
import com.pinecone.hydra.storage.file.external.NativeFileIdentity;
import com.pinecone.hydra.storage.file.remove.WindowsDirectory;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.UserDefinedFileAttributeView;
import java.util.UUID;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;

final class NativeComposition {
    private static final String TOKEN = "uofs.composition.identity";

    // Old releases attached publication attributes to the file. New receipts live in the journal.
    static String previousAttribute( Path file ) throws IOException {
        String name = "uofs.composition.attribute";
        if ( !Files.getFileStore( file ).supportsFileAttributeView( UserDefinedFileAttributeView.class ) ) {
            return null;
        }
        UserDefinedFileAttributeView view = Files.getFileAttributeView( file, UserDefinedFileAttributeView.class, LinkOption.NOFOLLOW_LINKS );
        if ( view == null || !view.list().contains( name ) || view.size( name ) > 512 ) {
            return null;
        }
        ByteBuffer data = ByteBuffer.allocate( 512 );
        view.read( name, data );
        return StandardCharsets.US_ASCII.decode( data.flip() ).toString();
    }

    static String create( Path path ) throws IOException {
        Files.createFile( path );
        try {
            String physical = NativeFileIdentity.physicalKey( path, false );
            if ( physical != null ) {
                return "p2:" + physical;
            }
            UserDefinedFileAttributeView attrs = Files.getFileAttributeView( path, UserDefinedFileAttributeView.class, LinkOption.NOFOLLOW_LINKS );
            String token = UUID.randomUUID().toString();
            if ( attrs == null || attrs.write( TOKEN, StandardCharsets.US_ASCII.encode( token ) ) != 36 || !token.equals( optionalToken( path ) ) ) {
                throw new IOException( "Cannot persist native staging identity." );
            }
            return token;
        }
        catch ( IOException | RuntimeException failure ) {
            Files.deleteIfExists( path );
            throw failure;
        }
    }

    static boolean matches( Path path, String szExpected ) throws IOException {
        if ( szExpected == null ) {
            return false;
        }
        String physical = NativeFileIdentity.physicalKey( path, false );
        if ( szExpected.startsWith( "p2:" ) ) {
            return physical != null && szExpected.equals( "p2:" + physical );
        }
        // Never reinterpret an in-flight upload's identity after an upgrade.
        if ( szExpected.matches( "[a-f0-9-]{36}" ) ) {
            return szExpected.equals( optionalToken( path ) );
        }
        BasicFileAttributes attrs = Files.readAttributes( path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS );
        return attrs.fileKey() != null && szExpected.equals( attrs.fileKey() + ":" + attrs.creationTime() );
    }

    static String optionalToken( Path path ) throws IOException {
        try {
            UserDefinedFileAttributeView view = Files.getFileAttributeView( path,
                    UserDefinedFileAttributeView.class, LinkOption.NOFOLLOW_LINKS );
            if ( view == null || !view.list().contains( TOKEN ) || view.size( TOKEN ) != 36 ) {
                return null;
            }
            ByteBuffer data = ByteBuffer.allocate( 36 );
            view.read( TOKEN, data );
            return StandardCharsets.US_ASCII.decode( data.flip() ).toString();
        }
        catch ( UnsupportedOperationException unavailable ) {
            return null;
        }
    }

    static void verify( StagingFileSegment segment, Path target ) throws IOException {
        if ( target == null || !segment.storage.getParent().equals( target.getParent() )
                || !segment.storage.getFileName().toString().matches( "[.]uofs-mpu-[a-f0-9-]{36}" )
                || !matches( segment.storage, segment.identity ) ) {
            throw new IOException( "Staging file identity changed." );
        }
    }

    static void discard( StagingFileSegment segment, Path target ) throws IOException {
        verify( segment, target );
        if ( WindowsDirectory.supports( segment.storage ) && segment.identity.startsWith( "p2:" ) ) {
            if ( !WindowsDirectory.unlinkPhysical( segment.storage, segment.identity.substring( 3 ) ) ) {
                throw new IOException( "Staging file removal not confirmed." );
            }
            return;
        }
        Files.delete( segment.storage );
    }

    static void write( StagingFileSegment segment, Path target, InputStream source ) throws IOException {
        verify( segment, target );
        try ( FileChannel channel = FileChannel.open( segment.storage, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS ) ) {
            channel.position( segment.offset );
            long remaining = segment.length;
            byte[] bytes = new byte[128 * 1024];
            while ( remaining > 0 ) {
                int n = source.read( bytes, 0, (int) Math.min( remaining, bytes.length ) );
                if ( n <= 0 ) {
                    throw new EOFException( "Truncated segment." );
                }
                ByteBuffer buffer = ByteBuffer.wrap( bytes, 0, n );
                while ( buffer.hasRemaining() ) {
                    channel.write( buffer );
                }
                remaining -= n;
            }
            channel.force( true );
            verify( segment, target );
        }
    }

    static void read( StagingFileSegment segment, Path target, OutputStream digest, FileChannel candidate ) throws IOException {
        verify( segment, target );
        try ( FileChannel channel = FileChannel.open( segment.storage, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS ) ) {
            channel.position( segment.offset );
            long remaining = segment.length;
            ByteBuffer block = ByteBuffer.allocate( 128 * 1024 );
            while ( remaining > 0 ) {
                block.clear().limit( (int) Math.min( remaining, block.capacity() ) );
                int n = channel.read( block );
                if ( n <= 0 ) {
                    throw new EOFException( "Incomplete native extent." );
                }
                digest.write( block.array(), 0, n );
                if ( candidate != null ) {
                    block.flip();
                    while ( block.hasRemaining() ) {
                        candidate.write( block );
                    }
                }
                remaining -= n;
            }
        }
    }

    static void publish( StagingFileSegment segment, Path target ) throws IOException {
        verify( segment, target );
        if ( Files.notExists( target, LinkOption.NOFOLLOW_LINKS ) ) {
            Files.createLink( target, segment.storage );
        }
        else {
            if ( !Files.isRegularFile( target, LinkOption.NOFOLLOW_LINKS ) ) {
                throw new IOException( "Invalid native target." );
            }
            Files.move( segment.storage, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING );
        }
    }
}
