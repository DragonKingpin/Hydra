package com.walnut.redstone.ether.red.uri;

import java.net.URI;

import com.pinecone.framework.system.prototype.Pinenut;
import com.walnut.redstone.ether.red.RedSchemes;
import com.walnut.redstone.ether.red.error.RedErrorCode;
import com.walnut.redstone.ether.red.error.RedProtocolException;

public class RedUriParser implements Pinenut {
    public RedUri parse( String value ) {
        URI uri = URI.create( value );
        String scheme = uri.getScheme();
        if ( !( RedSchemes.Red.equalsIgnoreCase( scheme ) || RedSchemes.S3.equalsIgnoreCase( scheme )
                || RedSchemes.Uofs.equalsIgnoreCase( scheme ) )
                || ( uri.getRawUserInfo() != null && ( !RedSchemes.Red.equalsIgnoreCase( scheme )
                        || uri.getRawAuthority().contains( ":" ) ) ) ) {
            throw new RedProtocolException( RedErrorCode.InvalidUri, "Invalid Red object URI." );
        }
        RedUri ret = new RedUri();
        ret.setRaw( value );
        String authority = uri.getRawAuthority();
        String path = uri.getRawPath() == null ? "/" : uri.getRawPath();
        if ( authority != null && uri.getRawUserInfo() == null && ( authority.contains( ":" ) || authority.contains( "." )
                || "localhost".equalsIgnoreCase( authority ) ) ) {
            int next = path.indexOf( '/', 1 );
            if ( path.length() < 2 || next == 1 ) {
                throw new RedProtocolException( RedErrorCode.InvalidUri, "Missing bucket." );
            }
            ret.setBucket( next < 0 ? path.substring( 1 ) : path.substring( 1, next ) );
            ret.setPath( next < 0 ? "/" : path.substring( next ) );
        }
        else {
            ret.setBucket( authority );
            ret.setPath( path );
        }
        if ( uri.getAuthority() == null || uri.getAuthority().trim().isEmpty() ) {
            ret.setNamespace( RedReservedPath.isReserved( ret.getPath() ) ? RedNamespace.Reserved : RedNamespace.Kernel );
        }
        else {
            ret.setNamespace( RedNamespace.Object );
        }
        return ret;
    }
}
