package com.pinecone.hydra.storage.volume.io;

import com.pinecone.hydra.storage.volume.medium.MediumIdentity;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.volume.VolumeConfig;
import com.pinecone.hydra.storage.volume.core.VolumePhysicalType;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;

public class LocalObjectDirectoryPhysicalAccessor implements PhysicalAccessor {
    private final MediumIdentity mIdentity;
    private volatile boolean mbClosed;
    protected final GUID         mGuid;
    protected final String       mName;
    protected final Path         mRootPath;
    protected final long         mCapacity;
    protected final VolumeConfig mConfig;

    public LocalObjectDirectoryPhysicalAccessor(
            GUID guid,
            String name,
            Path rootPath,
            long capacity,
            VolumeConfig config
    ) throws IOException {
        this.mGuid     = guid;
        this.mName     = name;
        this.mRootPath = rootPath;
        this.mCapacity = capacity;
        this.mConfig   = config;
        this.mIdentity = new MediumIdentity( rootPath, guid.toString(), VolumePhysicalType.OBJECT,
                config.getTitanHomeDirectory() );
        this.verifyMedium();
    }

    @Override
    public void verifyMedium() throws IOException {
        if ( this.mbClosed ) {
            throw new IOException( "Physical accessor has been invalidated." );
        }
        this.mIdentity.verify( 0L );
    }

    @Override
    public GUID getGuid() {
        return this.mGuid;
    }

    @Override
    public String getName() {
        return this.mName;
    }

    public Path getRootPath() {
        return this.mRootPath;
    }

    @Override
    public VolumePhysicalType getPhysicalType() {
        return VolumePhysicalType.OBJECT;
    }

    @Override
    public long getCapacity() {
        return this.mCapacity;
    }

    @Override
    public long getCommittedBytes() throws IOException {
        this.verifyMedium();
        final long[] usage = { 0L };
        Files.walkFileTree( this.mRootPath, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile( Path path,
                    BasicFileAttributes attributes ) {
                if ( attributes.isRegularFile() && !path.normalize().equals( LocalObjectDirectoryPhysicalAccessor.this.mIdentity.marker() ) ) {
                    usage[0] = Math.addExact( usage[0], attributes.size() );
                }
                return FileVisitResult.CONTINUE;
            }
        } );
        this.verifyMedium();
        return usage[0];
    }

    @Override
    public int read( long position, ByteBuffer dst ) {
        throw new UnsupportedOperationException( "Object directory physical accessor does not support block read" );
    }

    @Override
    public int write( long position, ByteBuffer src ) {
        throw new UnsupportedOperationException( "Object directory physical accessor does not support block write" );
    }

    @Override
    public void flush() {
    }

    @Override
    public void close() {
        this.mbClosed = true;
    }
}

