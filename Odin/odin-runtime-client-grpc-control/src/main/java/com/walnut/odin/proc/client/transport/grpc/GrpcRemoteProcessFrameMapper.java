package com.walnut.odin.proc.client.transport.grpc;

import com.pinecone.framework.util.json.JSON;
import com.walnut.odin.proc.entity.RemoteTerminationReport;
import com.walnut.odin.proc.entity.UProcessMirrorDTO;
import com.walnut.odin.proc.entity.UProcessRuntimeMeta;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.ProcessRuntimeMeta;
import com.walnut.odin.proc.server.transport.grpc.lifecycle.UProcessMirror;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

final class GrpcRemoteProcessFrameMapper {

    static UProcessMirrorDTO mirror( UProcessMirror source ) {
        Map<String, String> args = new LinkedHashMap<>();
        for ( String szArgument : source.getArgumentsList() ) {
            int nSeparator = szArgument.indexOf( '=' );
            if ( !szArgument.startsWith( "--" ) || nSeparator <= 2 ) {
                throw new IllegalArgumentException( "Expected --key=value startup argument." );
            }
            args.put( szArgument.substring( 2, nSeparator ), szArgument.substring( nSeparator + 1 ) );
        }
        UProcessMirrorDTO mirror = new UProcessMirrorDTO();
        mirror.setName( source.getProcessName() );
        mirror.setImageAddress( source.getImagePath() );
        mirror.setImageAddressURI( source.getImagePath().contains( "://" ) );
        mirror.setStartupArguments( JSON.stringify( args ) );
        mirror.setEnvironmentVariables( JSON.stringify( source.getEnvironmentMap() ) );
        return mirror;
    }

    static ProcessRuntimeMeta runtime( UProcessRuntimeMeta meta ) {
        return ProcessRuntimeMeta.newBuilder()
                .setPid( meta.getPID() )
                .setStatus( Objects.toString( meta.getStatus(), "" ) )
                .setStartTimeMillis( epochMillis( meta.getStartTime() ) )
                .setFinishTimeMillis( epochMillis( meta.getEndTime() ) )
                .setExitCode( meta.getExitCode() )
                .setMessage( Objects.toString( meta.getMessage(), "" ) )
                .setTerminationStatus( Objects.toString( meta.getTerminationStatus(), "" ) )
                .build();
    }

    static ProcessRuntimeMeta terminal( RemoteTerminationReport report ) {
        return ProcessRuntimeMeta.newBuilder()
                .setPid( report.getPID() )
                .setStatus( "Terminated" )
                .setTerminationStatus( report.optStatus().name() )
                .setFinishTimeMillis( System.currentTimeMillis() )
                .setExitCode( report.getExitCode() )
                .setMessage( Objects.toString( report.getErrorMsg(), "" ) )
                .build();
    }

    private static long epochMillis( String szTime ) {
        if ( szTime == null || szTime.isBlank() ) {
            return 0;
        }
        if ( szTime.indexOf( '-' ) < 0 ) {
            return Long.parseLong( szTime );
        }
        return LocalDateTime.parse( szTime.replace( ' ', 'T' ) ).atZone( ZoneId.systemDefault() ).toInstant().toEpochMilli();
    }
}
