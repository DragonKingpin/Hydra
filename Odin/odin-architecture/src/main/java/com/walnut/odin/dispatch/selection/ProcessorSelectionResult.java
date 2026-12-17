package com.walnut.odin.dispatch.selection;

public class ProcessorSelectionResult {

    public enum Reason {
        DESIGNATED,
        AFFINITY,
        AUTOMATIC,
        UNAVAILABLE
    }

    private final ProcessorSelectionCandidate candidate;
    private final Reason reason;

    public ProcessorSelectionResult( ProcessorSelectionCandidate candidate, Reason reason ) {
        this.candidate = candidate;
        this.reason = reason;
    }

    public ProcessorSelectionCandidate getCandidate() {
        return this.candidate;
    }

    public Reason getReason() {
        return this.reason;
    }
}
