package com.pinecone.hydra.file.ibatis.hydranium;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.entity.ibatis.GUID128TypeHandler;
import com.pinecone.hydra.entity.ibatis.GUIDTypeHandler;
import com.pinecone.hydra.file.ibatis.transaction.IbatisStorageExtension;
import com.pinecone.hydra.storage.file.source.FileMasterManipulator;
import com.pinecone.hydra.system.ko.driver.KOIMappingDriver;
import com.pinecone.slime.jelly.source.ibatis.IbatisClient;
import com.pinecone.ulf.util.guid.i128.UUID128;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.Before;
import org.junit.Test;

import java.io.InputStream;
import java.io.Reader;
import java.sql.Connection;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class StorageTransactionTest {
    private final GUID mBucket = new UUID128( "019e795e-7a86-7ade-81ec-2a8383a7b93b" );
    private FileMasterManipulator mFiles;
    private final IbatisStorageExtension<ProbeMapper> mProbe = new IbatisStorageExtension<>( ProbeMapper.class );

    public interface ProbeMapper extends Pinenut {
        @Select( "SELECT journal_status FROM hydra_uofs_journal WHERE guid='operation'" )
        String status();
    }

    @Before
    public void setUp() throws Exception {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL( "jdbc:h2:mem:storage-" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1" );
        try ( Connection connection = source.getConnection();
              Reader schema = Resources.getResourceAsReader( "storage/transaction/schema.sql" ) ) {
            RunScript.execute( connection, schema );
        }
        Configuration config = new Configuration( new Environment( "storage", new JdbcTransactionFactory(), source ) );
        config.getTypeHandlerRegistry().register( GUIDTypeHandler.class );
        config.getTypeHandlerRegistry().register( GUID128TypeHandler.class );
        String path = "mapper/kernel/file/transaction/FileCompositionMapper.xml";
        try ( InputStream stream = Resources.getResourceAsStream( path ) ) {
            new XMLMapperBuilder( stream, config, path, config.getSqlFragments() ).parse();
        }
        SqlSessionFactory factory = new SqlSessionFactoryBuilder().build( config );
        IbatisClient client = mock( IbatisClient.class );
        when( client.getConfiguration() ).thenReturn( config );
        when( client.openSession( false ) ).thenAnswer( ignored -> factory.openSession( false ) );
        doAnswer( call -> {
            config.addMapper( ProbeMapper.class );
            return null;
        } ).when( client ).addMapper( ProbeMapper.class );
        this.mFiles = new FileMasterManipulatorImpl( mock( KOIMappingDriver.class ), client );
        this.mFiles.registerStorageExtension( this.mProbe );
    }

    @Test
    public void participantReadsUncommittedStateAndRollsBackWithOwner() {
        assertThrows( IllegalStateException.class, () -> this.mFiles.storageTransaction( tx -> {
            tx.requireOne( tx.composition().begin( "operation", this.mBucket, "/file", "binding" ) );
            assertEquals( "WRITING", tx.extension( this.mProbe ).status() );
            tx.requireOne( tx.composition().claimPublication( "receipt", "wrong-operation" ) );
            return null;
        } ) );
        String status = this.mFiles.storageTransaction( tx -> tx.extension( this.mProbe ).status() );
        assertNull( status );
    }

    @Test
    public void independentCheckpointSurvivesLaterFailure() {
        this.mFiles.storageTransaction( tx -> {
            tx.requireOne( tx.composition().begin( "operation", this.mBucket, "/file", "binding" ) );
            tx.requireOne( tx.composition().claimPublication( "receipt", "operation" ) );
            return null;
        } );
        assertThrows( IllegalStateException.class, () -> this.mFiles.storageTransaction( tx -> {
            tx.requireOne( tx.composition().claimPublication( "duplicate", "operation" ) );
            return null;
        } ) );
        String status = this.mFiles.storageTransaction( tx -> tx.extension( this.mProbe ).status() );
        assertEquals( "COMMITTING", status );
    }
}
