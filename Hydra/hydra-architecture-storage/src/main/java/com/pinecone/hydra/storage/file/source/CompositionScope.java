package com.pinecone.hydra.storage.file.source;

import com.pinecone.framework.util.id.GUID;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Short-lived file mapper and parameterized statements bound to the same transaction. */
public final class CompositionScope {
    public final FileManipulator files;
    private final Connection mConnection;

    public CompositionScope( Connection connection, FileManipulator mapper ) {
        this.files = mapper;
        this.mConnection = connection;
    }

    @FunctionalInterface
    public interface Row<T> {
        T read( ResultSet row ) throws SQLException;
    }

    private void bind( PreparedStatement statement, Object[] args ) throws SQLException {
        for ( int i = 0; i < args.length; ++i ) {
            Object value = args[i];
            Object parameter = value;
            if ( value instanceof GUID ) {
                parameter = value.toString();
            }
            statement.setObject( i + 1, parameter );
        }
    }

    public int update( String sql, Object... args ) {
        try ( PreparedStatement statement = this.mConnection.prepareStatement( sql ) ) {
            this.bind( statement, args );
            return statement.executeUpdate();
        }
        catch ( SQLException e ) {
            throw new IllegalStateException( "Composition update failed.", e );
        }
    }

    public void requireOne( String sql, Object... args ) {
        if ( this.update( sql, args ) != 1 ) {
            throw new IllegalStateException( "Composition ownership changed." );
        }
    }

    public <T> T first( String sql, Row<T> decoder, Object... args ) {
        List<T> rows = this.list( sql, decoder, args );
        if ( rows.isEmpty() ) {
            return null;
        }
        return rows.get( 0 );
    }

    public <T> List<T> list( String sql, Row<T> decoder, Object... args ) {
        try ( PreparedStatement statement = this.mConnection.prepareStatement( sql ) ) {
            this.bind( statement, args );
            try ( ResultSet result = statement.executeQuery() ) {
                List<T> rows = new ArrayList<>();
                while ( result.next() ) {
                    rows.add( decoder.read( result ) );
                }
                return rows;
            }
        }
        catch ( SQLException e ) {
            throw new IllegalStateException( "Composition lookup failed.", e );
        }
    }
}
