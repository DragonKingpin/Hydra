package com.walnut.odin.dispatch.selection;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import com.walnut.odin.dispatch.ExecutionArchitects;
import com.walnut.odin.dispatch.TaskDispatchException;
import com.walnut.odin.dispatch.selection.ProcessorSelectionResult.Reason;

/** Selects a processor without creating a task, reserving capacity, or launching a process. */
public class ProcessorSelector {

    public ProcessorSelectionResult select(
            ProcessorSelectionRequest request, Collection<ProcessorSelectionCandidate> candidates
    ) throws TaskDispatchException {
        if ( request == null ) {
            throw new IllegalArgumentException( "Processor selection request is required." );
        }
        String execArch = ExecutionArchitects.normalizeExecArch( request.getExecArch() );
        Map<String, ProcessorSelectionCandidate> indexed = this.index( candidates );
        String designated = this.text( request.getDesignatedProcessor() );
        if ( designated != null ) {
            ProcessorSelectionCandidate candidate = indexed.get( designated );
            if ( candidate == null ) {
                throw new TaskDispatchException( "Designated processor `" + designated + "` not available." );
            }
            if ( !this.canRun( candidate, execArch ) ) {
                throw new TaskDispatchException(
                        "Designated processor `" + designated + "` cannot run exec_arch `" + execArch + "`."
                );
            }
            return new ProcessorSelectionResult( candidate, Reason.DESIGNATED );
        }

        ProcessorSelectionCandidate affinity = indexed.get( this.text( request.getAffinityProcessor() ) );
        if ( this.canRun( affinity, execArch ) ) {
            return new ProcessorSelectionResult( affinity, Reason.AFFINITY );
        }

        ProcessorSelectionCandidate best = null;
        for ( ProcessorSelectionCandidate candidate : indexed.values() ) {
            if ( candidate.isExclusive() || !this.canRun( candidate, execArch ) ) {
                continue;
            }
            if ( best == null || this.compareCandidates( candidate, best ) < 0 ) {
                best = candidate;
            }
        }
        return new ProcessorSelectionResult( best, best == null ? Reason.UNAVAILABLE : Reason.AUTOMATIC );
    }

    public boolean canRun( ProcessorSelectionCandidate candidate, String execArch ) {
        return candidate != null && ExecutionArchitects.canRun( candidate.getExecCaps(), execArch );
    }

    /** Common tie-breaker; task dispatch applies its existing capacity ordering first. */
    public int compareCandidates( ProcessorSelectionCandidate a, ProcessorSelectionCandidate b ) {
        if ( a.getPriority() != b.getPriority() ) {
            return Integer.compare( b.getPriority(), a.getPriority() );
        }
        return a.getIdentifier().compareTo( b.getIdentifier() );
    }

    protected Map<String, ProcessorSelectionCandidate> index( Collection<ProcessorSelectionCandidate> candidates ) {
        Map<String, ProcessorSelectionCandidate> indexed = new LinkedHashMap<>();
        if ( candidates == null ) {
            return indexed;
        }
        for ( ProcessorSelectionCandidate candidate : candidates ) {
            String identifier = candidate == null ? null : this.text( candidate.getIdentifier() );
            if ( identifier == null ) {
                continue;
            }
            if ( indexed.putIfAbsent( identifier, candidate ) != null ) {
                throw new IllegalArgumentException( "Duplicate processor identifier: " + identifier );
            }
        }
        return indexed;
    }

    protected String text( String value ) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }
}
