package dev.portfolio.mes;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;

/** One fresh fixed rehearsal DB only; real HTTP readiness and exact history restoration. */
public final class Stage6SchemaReadinessChecks {
    static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
    static final URI READY=URI.create("http://mes-api:8080/health/ready");
    static final List<String> checks=new ArrayList<>();
    static void ok(boolean b,String name){if(!b)throw new AssertionError(name);checks.add(name);}
    static int status()throws Exception{return HTTP.send(HttpRequest.newBuilder(READY).timeout(Duration.ofSeconds(5)).GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode();}
    static List<String> history(JdbcTemplate db){var out=new ArrayList<String>();for(var row:db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")){var normalized=new TreeMap<String,String>();row.forEach((k,v)->normalized.put(k,v==null?null:v.toString()));out.add(normalized.toString());}return out;}
    public static void main(String[] args)throws Exception {
        var runtime=Stage6Fixture.runtime();var admin=new JdbcTemplate(Stage6Fixture.admin());var before=history(admin);
        ok(status()==200,"strict_latest_schema_ready_http200");
        int rank=admin.queryForObject("SELECT MAX(installed_rank) FROM flyway_schema_history",Integer.class);
        int success=admin.queryForObject("SELECT success FROM flyway_schema_history WHERE installed_rank=?",Integer.class,rank);
        try{
            admin.update("UPDATE flyway_schema_history SET success=0 WHERE installed_rank=?",rank);
            ok(status()==503,"failed_known_migration_ready_http503");
        }finally{admin.update("UPDATE flyway_schema_history SET success=? WHERE installed_rank=?",success,rank);}
        ok(status()==200,"failed_migration_restored_ready_http200");
        int extra=rank+1;boolean added=false;
        try{
            admin.update("INSERT INTO flyway_schema_history(installed_rank,version,description,type,script,checksum,installed_by,execution_time,success) VALUES(?,'999','Synthetic readiness boundary','SQL','V999__stage6_synthetic_unknown.sql',NULL,CURRENT_USER(),0,1)",extra);added=true;
            ok(status()==503,"extra_unknown_migration_ready_http503");
        }finally{if(added&&admin.update("DELETE FROM flyway_schema_history WHERE installed_rank=? AND version='999' AND script='V999__stage6_synthetic_unknown.sql'",extra)!=1)throw new AssertionError("owned_history_fault_cleanup_failed");}
        ok(status()==200,"unknown_migration_removed_ready_http200");
        ok(before.equals(history(admin)),"full_flyway_history_exact_after_fault_recovery");
        ProductionMigration.verify();ok(true,"flyway_checksum_and_marker_validation_restored");
        System.out.println(new ObjectMapper().writeValueAsString(Map.of("status","PASS","defectId","S6-BE-READY-001","scope","formal-new-rehearsal-real-HTTP-schema-readiness-only","checks",checks,"operatingChanges",0)));
    }
}
