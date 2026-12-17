package com.walnut.odin.dispatch.selection;

/** A caller-supplied snapshot of a reachable processor eligible for this dispatch scope. */
public class ProcessorSelectionCandidate {

    private String identifier;
    private String execCaps;
    private boolean exclusive;
    private int priority;

    public ProcessorSelectionCandidate() {
    }

    public ProcessorSelectionCandidate( String identifier, String execCaps, boolean exclusive, int priority ) {
        this.identifier = identifier;
        this.execCaps = execCaps;
        this.exclusive = exclusive;
        this.priority = priority;
    }

    public String getIdentifier() {
        return this.identifier;
    }

    public void setIdentifier( String identifier ) {
        this.identifier = identifier;
    }

    public String getExecCaps() {
        return this.execCaps;
    }

    public void setExecCaps( String execCaps ) {
        this.execCaps = execCaps;
    }

    public boolean isExclusive() {
        return this.exclusive;
    }

    public void setExclusive( boolean exclusive ) {
        this.exclusive = exclusive;
    }

    public int getPriority() {
        return this.priority;
    }

    public void setPriority( int priority ) {
        this.priority = priority;
    }
}
