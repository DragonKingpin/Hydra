import com.pinecone.ulf.util.guid.i128.GuidAllocator128V7;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

// Java 11 source launcher; provide JDBC URL, username and password as three stdin lines.
public class InstanceExecGuidBackfill {
    public static void main( String[] args ) throws Exception {
        BufferedReader input = new BufferedReader( new InputStreamReader( System.in, StandardCharsets.UTF_8 ) );
        GuidAllocator128V7 allocator = new GuidAllocator128V7();
        String szRead = "SELECT id FROM odin_task_instance_exec WHERE guid IS NULL ORDER BY id LIMIT 500";
        String szWrite = "UPDATE odin_task_instance_exec SET guid = ?, update_time = update_time WHERE id = ? AND guid IS NULL";
        int nChanged = 0;
        try ( Connection db = DriverManager.getConnection( input.readLine(), input.readLine(), input.readLine() );
              PreparedStatement query = db.prepareStatement( szRead );
              PreparedStatement update = db.prepareStatement( szWrite ) ) {
            db.setAutoCommit( false );
            while ( true ) {
                List<Long> ids = new ArrayList<>();
                try ( ResultSet rows = query.executeQuery() ) {
                    while ( rows.next() ) {
                        ids.add( rows.getLong( 1 ) );
                    }
                }
                if ( ids.isEmpty() ) {
                    break;
                }
                for ( long nId : ids ) {
                    update.setString( 1, allocator.nextGUID().toString() );
                    update.setLong( 2, nId );
                    nChanged += update.executeUpdate();
                }
                db.commit();
            }
        }
        System.out.println( "Exec GUIDs assigned: " + nChanged );
    }
}
