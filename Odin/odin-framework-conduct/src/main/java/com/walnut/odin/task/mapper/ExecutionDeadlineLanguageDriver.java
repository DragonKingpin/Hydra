package com.walnut.odin.task.mapper;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.ibatis.executor.parameter.ParameterHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.scripting.xmltags.XMLLanguageDriver;

/** Apply the remaining budget to this select only, after connection acquisition and parameter binding. */
public final class ExecutionDeadlineLanguageDriver extends XMLLanguageDriver {

    @Override
    public ParameterHandler createParameterHandler( MappedStatement mapped, Object parameter, BoundSql sql ) {
        ParameterHandler delegate = super.createParameterHandler( mapped, parameter, sql );
        long deadline = (long) ( (Map<?, ?>) parameter ).get( "deadlineNanos" );
        return new ParameterHandler() {
            @Override
            public Object getParameterObject() {
                return delegate.getParameterObject();
            }

            @Override
            public void setParameters( PreparedStatement statement ) throws SQLException {
                delegate.setParameters( statement );
                long remaining = deadline - System.nanoTime();
                if ( remaining <= 0 ) {
                    throw new SQLTimeoutException( "Execution query deadline reached" );
                }
                int seconds = (int) Math.min( Integer.MAX_VALUE, TimeUnit.NANOSECONDS.toSeconds( remaining - 1 ) + 1 );
                int existing = statement.getQueryTimeout();
                if ( existing == 0 || seconds < existing ) {
                    statement.setQueryTimeout( seconds );
                }
            }
        };
    }
}
