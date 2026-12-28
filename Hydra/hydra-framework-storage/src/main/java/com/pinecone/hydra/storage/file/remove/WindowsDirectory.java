package com.pinecone.hydra.storage.file.remove;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.win32.StdCallLibrary;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Windows identity and empty-directory removal on the same handle, including long paths. */
public final class WindowsDirectory {
    private static final AtomicBoolean BRIDGE_WARNING = new AtomicBoolean();
    private static final int READ_DATA = 0x01;
    private static final int READ_ATTRIBUTES = 0x80;
    private static final int DELETE = 0x10000;
    private static final int SHARE_ALL = 7;
    private static final int OPEN_EXISTING = 3;
    private static final int OPEN_REPARSE_POINT = 0x00200000;
    private static final int BACKUP_SEMANTICS = 0x02000000;
    private static final int DIRECTORY = 0x10;
    private static final int REPARSE_POINT = 0x400;
    private static final int FILE_DISPOSITION_INFO = 4;

    private WindowsDirectory() {
    }

    public enum Removal { REMOVED, ABSENT, NOT_EMPTY, CHANGED, PENDING, FAILED }

    /** Keep JNA linkage behind the default Windows provider boundary. */
    public static boolean supports( Path path ) {
        return File.separatorChar == '\\' && path.getFileSystem() == FileSystems.getDefault();
    }

    private static String nativePath( Path path ) {
        String name = path.toAbsolutePath().normalize().toString();
        if ( name.startsWith( "\\\\?\\" ) || name.startsWith( "\\\\.\\" ) ) {
            return null;
        }
        if ( name.startsWith( "\\\\" ) ) {
            return "\\\\?\\UNC\\" + name.substring( 2 );
        }
        if ( name.length() >= 3 && name.charAt( 1 ) == ':' && name.charAt( 2 ) == '\\' ) {
            return "\\\\?\\" + name;
        }
        return null;
    }

    private static final class Result {
        String  mszKey;
        Removal mRemoval = Removal.FAILED;
    }

    private static Result inspect( Path path, String szExpected, boolean bDirectory, boolean bPhysical ) {
        Result result = new Result();
        if ( supports( path ) ) {
            try {
                NativeAccess.inspect( path, szExpected, bDirectory, bPhysical, result );
            }
            catch ( LinkageError unavailable ) {
                if ( BRIDGE_WARNING.compareAndSet( false, true ) ) {
                    Logger.getLogger( WindowsDirectory.class.getName() ).log( Level.WARNING,
                            "Windows file identity bridge unavailable; only Java file attributes can be used.", unavailable );
                }
            }
        }
        return result;
    }

    public static String identity( Path path, boolean bDirectory ) {
        return inspect( path, null, bDirectory, false ).mszKey;
    }

    public static String physicalKey( Path path, boolean bDirectory ) {
        return inspect( path, null, bDirectory, true ).mszKey;
    }

    public static boolean unlinkFile( Path path, String szExpected ) {
        return szExpected != null && inspect( path, szExpected, false, false ).mRemoval == Removal.REMOVED;
    }

    public static boolean unlinkPhysical( Path path, String szExpected ) {
        return szExpected != null && inspect( path, szExpected, false, true ).mRemoval == Removal.REMOVED;
    }

    static Removal removeEmpty( Path path, String szExpected ) {
        if ( szExpected == null ) {
            return Removal.FAILED;
        }
        Removal removal = inspect( path, szExpected, true, true ).mRemoval;
        if ( removal == Removal.REMOVED && !Files.notExists( path, LinkOption.NOFOLLOW_LINKS ) ) {
            return Removal.PENDING;
        }
        return removal;
    }

    private static final class NativeAccess {
        private interface Kernel extends StdCallLibrary {
            Pointer CreateFileW( WString name, int access, int sharing, Pointer security, int mode, int flags, Pointer template );
            boolean GetFileInformationByHandle( Pointer handle, int[] info );
            boolean GetFileInformationByHandleEx( Pointer handle, int type, byte[] info, int length );
            boolean SetFileInformationByHandle( Pointer handle, int type, byte[] info, int length );
            boolean CloseHandle( Pointer handle );
        }

        private static final Kernel API = Native.load( "kernel32", Kernel.class );
        private static final int FILE_ID_INFO = 18;

        private static String key( Pointer handle, Path path, int[] info ) {
            // FILE_ID_INFO: 64-bit volume serial and 128-bit file identifier (required on ReFS).
            byte[] full = new byte[24];
            if ( API.GetFileInformationByHandleEx( handle, FILE_ID_INFO, full, full.length ) ) {
                for ( int i = 8; i < full.length; ++i ) {
                    if ( full[i] != 0 ) {
                        return "id128:" + Base64.getUrlEncoder().withoutPadding().encodeToString( full );
                    }
                }
                return null;
            }
            int error = Native.getLastError();
            if ( ( error != 87 && error != 50 && error != 1 && error != 120 ) || ( info[11] | info[12] ) == 0 ) {
                return null;
            }
            try {
                if ( "ReFS".equalsIgnoreCase( Files.getFileStore( path ).type() ) ) {
                    return null;
                }
            }
            catch ( IOException unavailable ) {
                return null;
            }
            return info[7] + ":" + info[11] + ":" + info[12];
        }

        private static void inspect( Path path, String szExpected, boolean bDirectory, boolean bPhysical, Result result ) {
            String name = nativePath( path );
            if ( name == null ) {
                return;
            }
            int access = READ_ATTRIBUTES;
            if ( !bDirectory ) {
                // An SMB attributes-only open can return the previous file ID after rapid unlink and recreation.
                access |= READ_DATA;
            }
            if ( szExpected != null ) {
                access |= DELETE;
            }
            Pointer handle = API.CreateFileW( new WString( name ), access, SHARE_ALL, null, OPEN_EXISTING,
                    BACKUP_SEMANTICS | OPEN_REPARSE_POINT, null );
            if ( handle == null || Pointer.nativeValue( handle ) == -1L ) {
                int error = Native.getLastError();
                if ( error == 2 || error == 3 ) {
                    result.mRemoval = Removal.ABSENT;
                }
                return;
            }
            try {
                int[] info = new int[13];
                if ( !API.GetFileInformationByHandle( handle, info ) || ( info[0] & REPARSE_POINT ) != 0
                        || ( ( info[0] & DIRECTORY ) != 0 ) != bDirectory ) {
                    return;
                }
                String key = key( handle, path, info );
                if ( key == null ) {
                    return;
                }
                if ( !bDirectory && !bPhysical ) {
                    key += ":" + info[1] + ":" + info[2] + ":" + info[5] + ":" + info[6] + ":" + info[8] + ":" + info[9];
                }
                result.mszKey = key;
                if ( szExpected == null ) {
                    return;
                }
                if ( !key.equals( szExpected ) ) {
                    result.mRemoval = Removal.CHANGED;
                }
                else if ( API.SetFileInformationByHandle( handle, FILE_DISPOSITION_INFO, new byte[]{ 1 }, 1 ) ) {
                    result.mRemoval = Removal.REMOVED;
                }
                else if ( Native.getLastError() == 145 ) {
                    result.mRemoval = Removal.NOT_EMPTY;
                }
            }
            finally {
                API.CloseHandle( handle );
            }
        }
    }
}
