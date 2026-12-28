package com.walnut.redstone.ether.red;

public final class RedHeaders {
    public static final String ContentType = "Content-Type";
    public static final String ContentLength = "Content-Length";
    public static final String ETag = "ETag";
    public static final String KernelReadonly = "X-Red-Kernel-Readonly";

    public static final String PruneEmptyParents = "X-Red-Prune-Empty-Parents";

    public static boolean pruneEmptyParents( String value, boolean defaultValue ) {
        if ( value == null ) {
            return defaultValue;
        }
        if ( "true".equalsIgnoreCase( value ) ) {
            return true;
        }
        if ( "false".equalsIgnoreCase( value ) ) {
            return false;
        }
        throw new IllegalArgumentException( "Invalid " + PruneEmptyParents + " header." );
    }

    private RedHeaders() {
    }
}
