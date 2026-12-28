package com.pinecone.hydra.storage.file.transfer;

import com.pinecone.hydra.storage.file.transmit.channel.UFileChannel;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.LongConsumer;

/** A bounded read window avoids an expensive slice lookup for each small write buffer. */
final class TransferStream extends InputStream {
    private static final long CHECKPOINT = 64L * 1024 * 1024;
    private final UFileChannel mSource;
    private final LongConsumer mProgress;
    private final MessageDigest mDigest = newDigest();
    private final ByteBuffer mWindow = ByteBuffer.allocate( 1024 * 1024 ).limit( 0 );
    private long mBytes;
    private long mReported;
    private long mLast = System.nanoTime();

    TransferStream( UFileChannel source, LongConsumer progress ) {
        this.mSource = source;
        this.mProgress = progress;
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance( "SHA-256" );
        }
        catch ( NoSuchAlgorithmException impossible ) {
            throw new IllegalStateException( impossible );
        }
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        if ( this.read( one, 0, 1 ) < 0 ) {
            return -1;
        }
        return one[0] & 255;
    }

    @Override
    public int read( byte[] buffer, int offset, int length ) throws IOException {
        if ( length == 0 ) {
            return 0;
        }
        if ( !this.mWindow.hasRemaining() ) {
            this.mWindow.clear();
            if ( this.mSource.read( this.mWindow, this.mBytes ) <= 0 ) {
                this.mWindow.limit( 0 );
                return -1;
            }
            this.mWindow.flip();
        }
        int count = Math.min( length, this.mWindow.remaining() );
        this.mWindow.get( buffer, offset, count );
        this.mDigest.update( buffer, offset, count );
        this.mBytes += count;
        long now = System.nanoTime();
        if ( this.mBytes - this.mReported >= CHECKPOINT || now - this.mLast >= 1_000_000_000L ) {
            this.mProgress.accept( this.mBytes );
            this.mLast = now;
            this.mReported = this.mBytes;
        }
        return count;
    }

    byte[] finish( long size ) throws IOException {
        if ( this.mBytes != size || this.mSource.size() != size ) {
            throw new IOException( "Transfer source size changed." );
        }
        return this.mDigest.digest();
    }

    static void verify( UFileChannel channel, long size, byte[] expected ) throws IOException {
        MessageDigest digest = newDigest();
        try ( DigestOutputStream sink = new DigestOutputStream( OutputStream.nullOutputStream(), digest ) ) {
            if ( channel.size() != size || size > 0 && channel.read( 0, size, sink ) != size
                    || !MessageDigest.isEqual( expected, digest.digest() ) ) {
                throw new IOException( "Transfer content verification failed." );
            }
        }
    }
}
