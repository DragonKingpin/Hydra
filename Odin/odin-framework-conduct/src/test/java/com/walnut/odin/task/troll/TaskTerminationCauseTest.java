package com.walnut.odin.task.troll;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.walnut.odin.proc.entity.RemoteTerminationReport;

class TaskTerminationCauseTest {

    @Test
    void remoteFailuresPreserveTheProcessorMessageWithinTheInstanceColumn() {
        TrollTaskExecutionLauncher launcher = Mockito.mock( TrollTaskExecutionLauncher.class, Mockito.CALLS_REAL_METHODS );
        RemoteTerminationReport report = new RemoteTerminationReport();
        report.setExitCode( 17 );
        Assertions.assertTrue( launcher.terminationCause( report, null ).contains( "17" ) );
        Assertions.assertEquals( "Interrupted", launcher.terminationCause( report, "Interrupted" ) );

        report.setErrorMsg( "Unknown column 'invalid_field'" );
        Assertions.assertEquals( report.getErrorMsg(), launcher.terminationCause( report, null ) );
        report.setErrorMsg( "a".repeat( 508 ) + "\uD83D\uDC09" + "b".repeat( 10 ) );
        Assertions.assertEquals( "a".repeat( 508 ) + "\uD83D\uDC09...", launcher.terminationCause( report, null ) );
    }
}
