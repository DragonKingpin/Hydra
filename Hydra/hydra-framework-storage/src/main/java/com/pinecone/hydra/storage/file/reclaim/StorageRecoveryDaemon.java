package com.pinecone.hydra.storage.file.reclaim;

import com.pinecone.hydra.storage.volume.block.SimpleVolume;
import com.pinecone.hydra.storage.volume.core.VolumeMappingMode;
import com.pinecone.hydra.storage.file.KOMFileSystem;
import com.pinecone.hydra.storage.file.journal.TitanJournalRecoveryInstrument;
import java.io.IOException;
import com.pinecone.hydra.storage.volume.UniformVolumeManager;
import com.pinecone.hydra.storage.volume.VolumeManager;
import com.pinecone.hydra.storage.volume.capacity.DirectCapacity;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Owned by the process hosting the UOFS and volume kernels. */
public final class StorageRecoveryDaemon implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger( StorageRecoveryDaemon.class.getName() );
    private final KOMFileSystem mFs;
    private final VolumeManager mVolumes;
    private final FileReclaimer mReclaimer;
    private final DirectCapacity mCapacity;
    private final ScheduledExecutorService mWorker = Executors.newSingleThreadScheduledExecutor( task -> {
        Thread worker = new Thread( task, "hydra-storage-recovery" );
        worker.setDaemon( true );
        return worker;
    } );

    public StorageRecoveryDaemon( KOMFileSystem fs, VolumeManager volumes ) {
        this.mFs = fs;
        this.mVolumes = volumes;
        this.mReclaimer = new FileReclaimer( fs, volumes );
        if ( volumes instanceof UniformVolumeManager ) {
            this.mCapacity = ( (UniformVolumeManager) volumes ).capacity( fs.getFileMasterManipulator() );
        }
        else {
            this.mCapacity = null;
        }
        try {
            fs.getFileMasterManipulator().storageTransaction( tx -> {
                tx.recovery().checkReclaims();
                tx.recovery().checkReservations();
                tx.recovery().checkSegments();
                return null;
            } );
        }
        catch ( RuntimeException invalid ) {
            throw new IllegalStateException( "Storage host requires V1.3 staging segments and V1.5.6 "
                    + "reclaim and capacity tables; check the kernel schema.", invalid );
        }
    }

    /** Run exactly once after both kernels are available, before any consumers or workers. */
    public void recoverOnStartup( boolean enabled ) {
        // Complete this read-only pass before the first Journal, reservation or reclaim mutation.
        try {
            for ( var volume : this.mVolumes.listVolumes() ) {
                if ( volume instanceof SimpleVolume && volume.getMappingMode() != VolumeMappingMode.VOLUME_DIRECT_OBJECT ) {
                    var extent = ( (SimpleVolume) volume ).getBackingExtent();
                    long end = this.mFs.getFileMasterManipulator().storageTransaction(
                            tx -> tx.recovery().highOffset( volume.getGuid() ) );
                    if ( end > 0 && ( end > extent.getLength() || Math.addExact( extent.getPhysicalOffset(), end )
                            > extent.getPhysicalAccessor().getCommittedBytes() ) ) {
                        throw new IOException( "FAT exceeds physical length: " + volume.getGuid() );
                    }
                }
            }
        }
        catch ( IOException failure ) {
            throw new IllegalStateException( "Storage media not verified. Recovery has not started.", failure );
        }
        if ( !enabled || !this.mFs.getConfig().isJournalEnabled()
                || !this.mFs.getConfig().isJournalAutoRecoveryEnabled() ) {
            boolean unfinished = this.mFs.getFileMasterManipulator().storageTransaction(
                    tx -> tx.recovery().needsRecovery() );
            if ( unfinished ) {
                throw new IllegalStateException( "Pending storage recovery: check kernelConfig.enableJournalRecovery, "
                        + "storage.uofs.journalEnabled and storage.uofs.journalAutoRecoveryEnabled." );
            }
            return;
        }
        if ( this.mCapacity != null ) {
            try {
                this.mCapacity.recoverOnStartup();
            }
            catch ( IOException failure ) {
                throw new IllegalStateException( "Cannot settle interrupted storage reservations.", failure );
            }
        }
        new TitanJournalRecoveryInstrument( this.mFs, this.mVolumes ).recover();
        this.mReclaimer.resumeOnStartup();
        this.mReclaimer.sweep();
    }

    public void start() {
        this.mWorker.scheduleWithFixedDelay( this::recover, 0,
                this.mFs.getConfig().getReclaimPolicy().mnIntervalSeconds, TimeUnit.SECONDS );
    }

    private void recover() {
        try {
            this.mReclaimer.sweep();
        }
        catch ( RuntimeException failure ) {
            LOG.log( Level.WARNING, "Deferred file recovery.", failure );
        }
        try {
            if ( this.mCapacity != null ) {
                this.mCapacity.recover();
            }
        }
        catch ( Exception failure ) {
            LOG.log( Level.WARNING, "Deferred capacity recovery.", failure );
        }
    }

    @Override
    public void close() {
        this.mWorker.shutdown();
    }
}
