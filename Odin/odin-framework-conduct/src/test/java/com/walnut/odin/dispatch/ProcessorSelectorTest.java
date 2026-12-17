package com.walnut.odin.dispatch;

import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import com.walnut.odin.dispatch.selection.ProcessorSelectionCandidate;
import com.walnut.odin.dispatch.selection.ProcessorSelectionRequest;
import com.walnut.odin.dispatch.selection.ProcessorSelectionResult;
import com.walnut.odin.dispatch.selection.ProcessorSelectionResult.Reason;
import com.walnut.odin.dispatch.selection.ProcessorSelector;

class ProcessorSelectorTest {

    private final ProcessorSelector selector = new ProcessorSelector();

    @Test
    void designatedOverridesAffinityAndAutomaticPriority() throws Exception {
        ProcessorSelectionCandidate designated = candidate( "designated", true, 0 );
        ProcessorSelectionCandidate affinity = candidate( "affinity", false, 100 );

        ProcessorSelectionResult result = this.selector.select(
                request( "designated", "affinity" ), List.of( affinity, designated )
        );

        Assertions.assertSame( designated, result.getCandidate() );
        Assertions.assertEquals( Reason.DESIGNATED, result.getReason() );
    }

    @Test
    void missingDesignatedDoesNotFallBack() {
        TaskDispatchException error = Assertions.assertThrows( TaskDispatchException.class,
                () -> this.selector.select( request( "missing", "available" ), List.of( candidate( "available", false, 0 ) ) )
        );
        Assertions.assertTrue( error.getMessage().contains( "Designated processor `missing` not available" ) );
    }

    @Test
    void incompatibleDesignatedDoesNotFallBack() {
        ProcessorSelectionCandidate incompatible = candidate( "native", false, 0 );
        incompatible.setExecCaps( "[\"NATIVE_JAR\"]" );

        TaskDispatchException error = Assertions.assertThrows( TaskDispatchException.class,
                () -> this.selector.select(
                        request( "native", "python" ), List.of( incompatible, candidate( "python", false, 0 ) )
                )
        );
        Assertions.assertTrue( error.getMessage().contains( "cannot run exec_arch `PY_ARTIFACT`" ) );
    }

    @Test
    void affinityCanSelectExclusiveProcessor() throws Exception {
        ProcessorSelectionCandidate affinity = candidate( "affinity", true, 0 );
        ProcessorSelectionResult result = this.selector.select(
                request( null, "affinity" ), List.of( candidate( "preferred", false, 100 ), affinity )
        );

        Assertions.assertSame( affinity, result.getCandidate() );
        Assertions.assertEquals( Reason.AFFINITY, result.getReason() );
    }

    @Test
    void missingOrIncompatibleAffinityFallsBackToAutomatic() throws Exception {
        ProcessorSelectionCandidate incompatible = candidate( "native", false, 100 );
        incompatible.setExecCaps( "[\"NATIVE_JAR\"]" );
        ProcessorSelectionCandidate automatic = candidate( "python", false, 0 );

        for ( String affinity : List.of( "missing", "native" ) ) {
            ProcessorSelectionResult result = this.selector.select(
                    request( null, affinity ), List.of( incompatible, automatic )
            );
            Assertions.assertSame( automatic, result.getCandidate() );
            Assertions.assertEquals( Reason.AUTOMATIC, result.getReason() );
        }
    }

    @Test
    void automaticSelectionUsesPriorityThenIdentifierRegardlessOfCandidateOrder() throws Exception {
        ProcessorSelectionCandidate first = candidate( "a", false, 20 );
        ProcessorSelectionCandidate second = candidate( "b", false, 20 );
        ProcessorSelectionCandidate lowerPriority = candidate( "0", false, 10 );
        ProcessorSelectionCandidate exclusive = candidate( "exclusive", true, 100 );

        for ( List<ProcessorSelectionCandidate> candidates : List.of(
                List.of( exclusive, second, lowerPriority, first ),
                List.of( first, lowerPriority, second, exclusive )
        ) ) {
            ProcessorSelectionResult result = this.selector.select( request( null, null ), candidates );
            Assertions.assertSame( first, result.getCandidate() );
            Assertions.assertEquals( Reason.AUTOMATIC, result.getReason() );
        }
    }

    @Test
    void malformedCapabilitiesDoNotParticipateInAutomaticSelection() throws Exception {
        ProcessorSelectionCandidate invalid = candidate( "invalid", false, 100 );
        invalid.setExecCaps( "[\"PY_ARTIFACT\",\"UNSUPPORTED\"]" );
        ProcessorSelectionCandidate valid = candidate( "valid", false, 0 );

        Assertions.assertSame( valid, this.selector.select(
                request( null, null ), List.of( invalid, valid )
        ).getCandidate() );
    }

    @Test
    void noEligibleAutomaticCandidateReturnsUnavailable() throws Exception {
        for ( List<ProcessorSelectionCandidate> candidates : List.of(
                List.<ProcessorSelectionCandidate>of(), List.of( candidate( "exclusive", true, 0 ) )
        ) ) {
            ProcessorSelectionResult result = this.selector.select( request( null, null ), candidates );
            Assertions.assertNull( result.getCandidate() );
            Assertions.assertEquals( Reason.UNAVAILABLE, result.getReason() );
        }
    }

    @Test
    void blankOptionsMeanAutomaticAndDoNotMutateTheRequest() throws Exception {
        ProcessorSelectionRequest request = request( " ", "\t" );
        ProcessorSelectionCandidate candidate = candidate( "python", false, 0 );

        ProcessorSelectionResult result = this.selector.select( request, List.of( candidate ) );

        Assertions.assertSame( candidate, result.getCandidate() );
        Assertions.assertEquals( Reason.AUTOMATIC, result.getReason() );
        Assertions.assertEquals( " ", request.getDesignatedProcessor() );
        Assertions.assertEquals( "\t", request.getAffinityProcessor() );
    }

    @Test
    void ambiguousCandidateIdentifiersFailExplicitly() {
        Assertions.assertThrows( IllegalArgumentException.class,
                () -> this.selector.select( request( null, null ), List.of(
                        candidate( "duplicate", false, 0 ), candidate( "duplicate", true, 0 )
                ) )
        );
    }

    private static ProcessorSelectionRequest request( String designated, String affinity ) {
        ProcessorSelectionRequest request = new ProcessorSelectionRequest();
        request.setExecArch( "PY_ARTIFACT" );
        request.setDesignatedProcessor( designated );
        request.setAffinityProcessor( affinity );
        return request;
    }

    private static ProcessorSelectionCandidate candidate( String identifier, boolean exclusive, int priority ) {
        return new ProcessorSelectionCandidate( identifier, "[\"PY_ARTIFACT\"]", exclusive, priority );
    }
}
