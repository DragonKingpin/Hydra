package com.pinecone.hydra.storage.bucket;

import java.util.Locale;
import java.util.regex.Pattern;

public final class BucketIdentifiers {
    private static final Pattern STANDARD = Pattern.compile( "[a-z0-9]+(?:-[a-z0-9]+)*" );

    private BucketIdentifiers() {
    }

    public static String generate( String user, String name ) {
        String candidate = ( user.trim() + "-" + name.trim() ).toLowerCase( Locale.ROOT )
                .replace( '_', '-' ).replaceAll( "-+", "-" );
        return requireStandard( candidate );
    }

    public static String requireStandard( String identifier ) {
        if ( identifier == null || identifier.length() < 3 || identifier.length() > 63
                || !STANDARD.matcher( identifier ).matches() || identifier.startsWith( "sthree-" )
                || identifier.startsWith( "amzn-s3-demo-" ) || identifier.endsWith( "-s3alias" ) ) {
            throw new IllegalArgumentException( "Invalid bucket identifier. Use 3-63 lowercase letters, digits and single hyphens, or specify a different identifier." );
        }
        return identifier;
    }
}
