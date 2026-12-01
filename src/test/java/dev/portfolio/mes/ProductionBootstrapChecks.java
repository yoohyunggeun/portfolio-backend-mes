package dev.portfolio.mes;

import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.DefaultTransactionStatus;

/** Formal new-control checks. Only the disposable, fixed rehearsal database is accepted. */
public final class ProductionBootstrapChecks {
    static final ObjectMapper JSON=new ObjectMapper();
    static final List<String> CHECKS=new ArrayList<>();
    static DemoService demo;static DemoBootstrap bootstrap;static JdbcTemplate admin;
    static final List<JsonNode> owners=new ArrayList<>();
    static void ok(boolean value,String name){if(!value)throw new AssertionError(name);CHECKS.add(name);}
    interface Action{void run()throws Exception;}
    static void denied(int status,String code,Action action,String name)throws Exception{try{action.run();throw new AssertionError(name+" missing denial");}catch(Problem p){ok(p.status==status&&p.code.equals(code),name);}}
    static JsonNode json(Object... pairs){var n=JSON.createObjectNode();for(int i=0;i<pairs.length;i+=2)n.put(pairs[i].toString(),pairs[i+1].toString());return n;}
    static JsonNode owner(){String key=Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.SecureRandom.getSeed(32));JsonNode n=json("ownerKey",key,"actorKey",DemoModel.roles().keySet().stream().sorted().findFirst().orElseThrow());owners.add(n);return n;}
    static Map<String,Object> open(JsonNode owner){return bootstrap.request(owner,"open");}
    @SuppressWarnings("unchecked") static Map<String,Object> space(Map<String,Object> response){return (Map<String,Object>)response.get("space");}
    static JsonNode context(JsonNode owner,Map<String,Object> response){return json("ownerKey",owner.path("ownerKey").asText(),"contextId",response.get("contextId"));}
    static JsonNode renew(JsonNode owner,Map<String,Object> response,String key){return json("ownerKey",owner.path("ownerKey").asText(),"actorKey",owner.path("actorKey").asText(),"expectedContextId",response.get("contextId"),"renewalKey",key);}
    static void resetTestRates(){admin.update("UPDATE demo_control SET read_window=0,read_used=0,write_window=0,write_used=0,pdf_window=0,pdf_used=0,provision_window=0,provision_used=0 WHERE id=1");}
    static HttpServletRequest request(String owner,String context,String token,String gateway){Map<String,String> headers=new HashMap<>();headers.put("X-Demo-Owner",owner);headers.put("X-Demo-Context",context);headers.put("Authorization","Bearer "+token);if(gateway!=null)headers.put("X-Demo-Gateway",gateway);return (HttpServletRequest)Proxy.newProxyInstance(ProductionBootstrapChecks.class.getClassLoader(),new Class<?>[]{HttpServletRequest.class},(p,m,a)->m.getName().equals("getHeader")?headers.get(a[0]):null);}
    static List<String> projection(){var result=new ArrayList<String>();for(String table:admin.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() ORDER BY table_name",String.class)){if(table.equals("demo_control"))continue;if(!table.matches("[a-z_]+"))throw new AssertionError("unsafe table");for(var row:admin.queryForList("SELECT * FROM `"+table+"`")){var normalized=new TreeMap<String,String>();row.forEach((k,v)->normalized.put(k,v==null?null:v instanceof byte[] bytes?HexFormat.of().formatHex(bytes):v.toString()));try{result.add(table+JSON.writeValueAsString(normalized));}catch(Exception e){throw new IllegalStateException(e);}}}Collections.sort(result);return result;}
    static void close(JsonNode owner,Map<String,Object> response){bootstrap.request(context(owner,response),"close");demo.tick();ok("DELETED".equals(space(bootstrap.request(context(owner,response),"status")).get("state")),"closed_owned_space_deleted_"+CHECKS.size());}
    public static void main(String[] args)throws Exception {
        if(!"production-rehearsal-v1".equals(System.getenv("DEMO_RUN_MODE")))throw new IllegalStateException("disposable_rehearsal_only");
        RuntimeConfig.prepare();Guard.check();ProductionMigration.verify();
        String url=RuntimeConfig.value("MES_DB_URL");
        if(!url.startsWith("jdbc:mysql://demo-mysql:3306/portfolio_demo_mes?"))throw new IllegalStateException("fixed_disposable_database_only");
        String password=RuntimeConfig.secret("STAGE6_TEST_ROOT_PASSWORD_FILE","/run/secrets/stage6-test-root-password");
        DriverManagerDataSource mainSource=new DriverManagerDataSource();mainSource.setUrl(url);mainSource.setConnectionProperties(ProductionMigration.credentials(RuntimeConfig.value("MES_DB_USER"),RuntimeConfig.value("MES_DB_PASSWORD")));
        DriverManagerDataSource adminSource=new DriverManagerDataSource();adminSource.setUrl(url);adminSource.setConnectionProperties(ProductionMigration.credentials("root",password));admin=new JdbcTemplate(adminSource);
        demo=new DemoService(new JdbcTemplate(mainSource),new DataSourceTransactionManager(mainSource),JSON);bootstrap=new DemoBootstrap(demo);
        try{
            JsonNode a=owner(),b=owner();resetTestRates();
            var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
            Map<String,Object> first,second;
            try{Future<Map<String,Object>> x=pool.submit(()->{start.await();return open(a);});Future<Map<String,Object>> y=pool.submit(()->{start.await();return open(a);});start.countDown();first=x.get(15,TimeUnit.SECONDS);second=y.get(15,TimeUnit.SECONDS);}finally{pool.shutdownNow();}
            ok(first.get("contextId").equals(second.get("contextId"))&&first.get("issuedAt").equals(second.get("issuedAt"))&&space(first).get("spaceId").equals(space(second).get("spaceId")),"concurrent_initial_owner_single_binding_space");
            ok(space(first).get("sessionToken").equals(space(second).get("sessionToken")),"same_actor_concurrent_session_stable");
            ok(admin.queryForObject("SELECT COUNT(*) FROM demo_bootstrap WHERE owner_hash=?",Long.class,DemoService.sha(a.path("ownerKey").asText()))==1,"same_owner_exact_one_binding");
            var recovered=bootstrap.recover(json("ownerKey",a.path("ownerKey").asText()));ok(recovered.get("contextId").equals(first.get("contextId"))&&recovered.get("issuedAt").equals(first.get("issuedAt")),"cookie_loss_recovers_existing_binding_without_new_space");
            var other=open(b);ok(!first.get("contextId").equals(other.get("contextId"))&&!space(first).get("scopeId").equals(space(other).get("scopeId")),"different_owners_separate_scope");
            String token=space(first).get("sessionToken").toString(),context=first.get("contextId").toString();
            bootstrap.authorize(request(a.path("ownerKey").asText(),context,token,"Bearer "+demo.secret));ok(true,"domain_gateway_owner_context_current_token_positive");
            denied(401,"demo_gateway_unauthorized",()->bootstrap.authorize(request(a.path("ownerKey").asText(),context,token,null)),"domain_token_without_gateway_denied");
            denied(404,"not_found",()->bootstrap.authorize(request(b.path("ownerKey").asText(),other.get("contextId").toString(),token,"Bearer "+demo.secret)),"foreign_owner_cannot_use_other_actor_session");
            denied(409,"demo_context_changed",()->bootstrap.authorize(request(a.path("ownerKey").asText(),UUID.randomUUID().toString(),token,"Bearer "+demo.secret)),"foreign_context_rejected_before_domain");
            String renewal=UUID.randomUUID().toString();denied(409,"demo_cleanup_pending",()->open(renew(a,first,renewal)),"active_space_cannot_renew");
            close(a,first);resetTestRates();
            var renewed=open(renew(a,first,renewal));var replay=open(renew(a,first,renewal));
            ok(renewed.get("contextId").equals(replay.get("contextId"))&&space(renewed).get("spaceId").equals(space(replay).get("spaceId")),"renew_ack_retry_same_key_same_generation");
            denied(409,"demo_context_changed",()->open(renew(a,first,UUID.randomUUID().toString())),"same_old_context_different_renew_key_conflict");
            denied(409,"demo_context_changed",()->open(json("ownerKey",a.path("ownerKey").asText(),"actorKey",a.path("actorKey").asText(),"expectedContextId",first.get("contextId"))),"old_tab_open_does_not_follow_new_context");
            close(a,renewed);close(b,other);resetTestRates();
            // An insert fault occurs before external fsync: no binding or tenant projection is committed.
            JsonNode failed=owner();List<String> before=projection();
            admin.execute("CREATE TRIGGER stage6_bootstrap_insert_fault BEFORE INSERT ON demo_bootstrap FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='synthetic_stage6_fault'");
            try{try{open(failed);throw new AssertionError("missing trigger fault");}catch(DataAccessException expected){ok(projection().equals(before),"binding_insert_fault_full_database_projection_rollback");}}
            finally{admin.execute("DROP TRIGGER stage6_bootstrap_insert_fault");}
            // Actual durable commit, followed by deliberately lost acknowledgement.
            resetTestRates();JsonNode ack=owner();AtomicBoolean lose=new AtomicBoolean(true);
            var original=demo.tx.getTransactionManager();
            demo.tx.setTransactionManager(new DataSourceTransactionManager(demo.pool){@Override protected void doCommit(DefaultTransactionStatus status){super.doCommit(status);if(lose.getAndSet(false))throw new TransactionSystemException("synthetic_commit_ack_lost");}});
            try{denied(503,"outcome_unknown",()->bootstrap.binding(ack,true),"outer_bootstrap_actual_commit_ack_classified_503");}finally{demo.tx.setTransactionManager(original);}
            var ackRecovered=bootstrap.recover(json("ownerKey",ack.path("ownerKey").asText()));var ackOpen=open(ack);ok(ackRecovered.get("contextId").equals(ackOpen.get("contextId")),"ack_recovery_preserves_committed_context");
            ok(admin.queryForObject("SELECT COUNT(*) FROM demo_bootstrap WHERE owner_hash=?",Long.class,DemoService.sha(ack.path("ownerKey").asText()))==1,"ack_retry_exactly_one_binding");close(ack,ackOpen);resetTestRates();
            // Restoring a database without its already-issued binding is blocked by the external journal.
            var row=admin.queryForMap("SELECT * FROM demo_bootstrap WHERE owner_hash=?",DemoService.sha(ack.path("ownerKey").asText()));
            admin.update("DELETE FROM demo_bootstrap WHERE owner_hash=?",row.get("owner_hash"));
            try{denied(503,"demo_unavailable",()->open(ack),"missing_restored_binding_cannot_reissue_or_reset_budget");}
            finally{admin.update("INSERT INTO demo_bootstrap(owner_hash,context_id,epoch,issued_at,previous_context,renewal_key) VALUES(?,?,?,?,?,?)",row.get("owner_hash"),row.get("context_id"),row.get("epoch"),row.get("issued_at"),row.get("previous_context"),row.get("renewal_key"));}
            ok(bootstrap.recover(json("ownerKey",ack.path("ownerKey").asText())).get("contextId").equals(ackOpen.get("contextId")),"exact_binding_restoration_recovers_identity_only");
            // fsync succeeds but the actual JDBC transaction is rolled back before an acknowledgement.
            resetTestRates();JsonNode rollback=owner();AtomicBoolean roll=new AtomicBoolean(true);
            demo.tx.setTransactionManager(new DataSourceTransactionManager(demo.pool){@Override protected void doCommit(DefaultTransactionStatus status){if(roll.getAndSet(false)){super.doRollback(status);throw new TransactionSystemException("synthetic_rollback_after_fsync");}super.doCommit(status);}});
            try{denied(503,"outcome_unknown",()->bootstrap.binding(rollback,true),"fsync_before_actual_rollback_reports_unknown");}finally{demo.tx.setTransactionManager(original);}
            String ownerHash=DemoService.sha(rollback.path("ownerKey").asText());
            ok(admin.queryForObject("SELECT COUNT(*) FROM demo_bootstrap WHERE owner_hash=?",Long.class,ownerHash)==0&&bootstrap.latest.containsKey(ownerHash),"external_fsync_ahead_of_rolled_back_database_observed");
            denied(503,"demo_unavailable",()->open(rollback),"fsync_ahead_binding_fails_closed_no_reprovision");
            denied(503,"demo_unavailable",()->bootstrap.recover(json("ownerKey",rollback.path("ownerKey").asText())),"fsync_ahead_recovery_query_does_not_claim_unregistered");
            String[] record=bootstrap.latest.get(ownerHash).split(":",-1);
            ok(record.length==6&&record[0].equals(demo.epoch)&&record[1].equals(ownerHash)&&record[4].equals("-")&&record[5].equals("-"),"reconcile_uses_exact_original_metadata_from_journal");
            // This job has no HTTP listeners or concurrent clients. Only the one new failed metadata row is reconciled.
            admin.update("INSERT INTO demo_bootstrap(owner_hash,context_id,epoch,issued_at,previous_context,renewal_key) VALUES(?,?,?,?,NULL,NULL)",record[1],record[2],record[0],Timestamp.from(Instant.ofEpochMilli(Long.parseLong(record[3]))));
            var repaired=bootstrap.recover(json("ownerKey",rollback.path("ownerKey").asText()));
            ok(repaired.get("contextId").equals(record[2]),"operator_exact_metadata_reconcile_restores_availability_without_new_uuid");
            var repairOpen=open(rollback);close(rollback,repairOpen);
            // Bounds and current role are exercised by the domain campaign; these are new control cases only.
            ok(admin.queryForObject("SELECT COUNT(*) FROM demo_space WHERE state<>'DELETED'",Long.class)==0,"new_control_test_spaces_all_deleted");
            ok(admin.queryForObject("SELECT COUNT(*) FROM demo_lease",Long.class)==0&&admin.queryForObject("SELECT COUNT(*) FROM demo_actor",Long.class)==0,"cleanup_removes_all_owned_actors_leases");
            System.out.println(JSON.writeValueAsString(Map.of("status","PASS","scope","formal-stage6-new-durable-control-only","checks",CHECKS,"testMode","production-rehearsal-v1","operatingChanges",0)));
        }finally{
            for(JsonNode owner:owners)try{resetTestRates();var binding=bootstrap.recover(json("ownerKey",owner.path("ownerKey").asText()));bootstrap.request(json("ownerKey",owner.path("ownerKey").asText(),"contextId",binding.get("contextId")),"close");}catch(Exception ignored){}
            demo.tick();bootstrap.stop();demo.stop();
        }
    }
}
