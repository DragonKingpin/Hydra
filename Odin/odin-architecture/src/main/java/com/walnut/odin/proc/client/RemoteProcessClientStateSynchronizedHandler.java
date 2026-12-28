package com.walnut.odin.proc.client;

@FunctionalInterface
public interface RemoteProcessClientStateSynchronizedHandler {

    void afterControlStateSynchronized( String szReason );
}
