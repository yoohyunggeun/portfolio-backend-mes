package dev.portfolio.mes;
import com.fasterxml.jackson.databind.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

/** Actual DB admission boundaries; independent windows are reset, not a throughput benchmark. */
public final class Stage6AdmissionChecks {
    static final ObjectMapper JSON=new ObjectMapper();static DemoService d;static DemoBootstrap b;
    static final List<String> names=new ArrayList<>();static final List<JsonNode> owners=new ArrayList<>();static JdbcTemplate admin;
    record Space(JsonNode owner,Map<String,Object> response){@SuppressWarnings("unchecked") Map<String,Object> value(){return (Map<String,Object>)response.get("space");}String id(){return value().get("spaceId").toString();}String token(){return value().get("sessionToken").toString();}String scope(){return value().get("scopeId").toString();}}
    static void ok(boolean value,String name){if(!value)throw new AssertionError(name);names.add(name);}
    interface Action{void run()throws Exception;}
    static void denied(int status,String code,Action action,String name)throws Exception{try{action.run();throw new AssertionError(name);}catch(Problem p){ok(p.status==status&&p.code.equals(code),name);}}
    static JsonNode owner(){var n=JSON.createObjectNode().put("ownerKey",Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.SecureRandom.getSeed(32))).put("actorKey",DemoModel.task()?"adminA":"managerA");owners.add(n);return n;}
    static JsonNode control(Space s){return JSON.createObjectNode().put("ownerKey",s.owner.path("ownerKey").asText()).put("contextId",s.response.get("contextId").toString());}
    static Space open()throws Exception{Stage6Fixture.resetIndependentWindows(d);JsonNode owner=owner();return new Space(owner,b.request(owner,"open"));}
    static void close(Space s){Stage6Fixture.resetIndependentWindows(d);b.request(control(s),"close");d.tick();}
    static DemoService.Lease enter(Space s,boolean write,String key)throws Exception{return d.enter("Bearer "+s.token(),write?"POST":"GET",DemoModel.task()?"/api/v1/projects/"+s.scope()+"/tasks":"/api/v1/admission-check",write?"{}".getBytes(java.nio.charset.StandardCharsets.US_ASCII):new byte[0],null,key);}
    public static void main(String[] args)throws Exception {
        var runtime=Stage6Fixture.runtime();admin=new JdbcTemplate(Stage6Fixture.admin());
        d=new DemoService(new JdbcTemplate(runtime),new DataSourceTransactionManager(runtime),JSON);d.timer.shutdownNow();d.timer.awaitTermination(5,TimeUnit.SECONDS);b=new DemoBootstrap(d);
        try{
            Space a=open(),other=open();Stage6Fixture.resetIndependentWindows(d);
            JsonNode capacity=owner();long spaces=admin.queryForObject("SELECT COUNT(*) FROM demo_space",Long.class),actors=admin.queryForObject("SELECT COUNT(*) FROM demo_actor",Long.class),users=admin.queryForObject("SELECT COUNT(*) FROM app_user",Long.class);
            denied(503,"demo_capacity",()->b.request(capacity,"open"),"active_space_cap_rejects_third_visitor");
            ok(admin.queryForObject("SELECT COUNT(*) FROM demo_space",Long.class)==spaces&&admin.queryForObject("SELECT COUNT(*) FROM demo_actor",Long.class)==actors&&admin.queryForObject("SELECT COUNT(*) FROM app_user",Long.class)==users,"capacity_failure_no_partial_space_actor_user_seed");
            var pending=b.recover(JSON.createObjectNode().put("ownerKey",capacity.path("ownerKey").asText()));
            ok(admin.queryForObject("SELECT provision_used FROM demo_control WHERE id=1",Integer.class)==1,"one_logical_binding_uses_one_provision_budget");
            Stage6Fixture.resetIndependentWindows(d);var w=enter(a,true,UUID.randomUUID().toString());try{
                denied(409,"demo_request_busy",()->enter(other,true,UUID.randomUUID().toString()),"global_write_inflight_one_boundary");
                ok(admin.queryForObject("SELECT COUNT(*) FROM demo_lease WHERE is_write=TRUE",Long.class)==1,"global_write_lease_count_exact_one");
            }finally{d.leave(w);}
            Stage6Fixture.resetIndependentWindows(d);var reads=new ArrayList<DemoService.Lease>();try{
                for(int i=0;i<d.maxFlight;i++)reads.add(enter(a,false,null));
                denied(409,"demo_request_busy",()->enter(other,false,null),"global_inflight_two_boundary");
                ok(admin.queryForObject("SELECT COUNT(*) FROM demo_lease",Long.class)==d.maxFlight,"global_lease_count_exact_configured_cap");
            }finally{for(var lease:reads)d.leave(lease);}
            Stage6Fixture.resetIndependentWindows(d);admin.update("UPDATE demo_space SET write_attempts=59 WHERE id=?",a.id());
            var workers=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);var statuses=new ConcurrentLinkedQueue<Integer>();var leases=new ConcurrentLinkedQueue<DemoService.Lease>();
            try{var jobs=new ArrayList<Future<?>>();for(int i=0;i<2;i++)jobs.add(workers.submit(()->{try{go.await();leases.add(enter(a,true,UUID.randomUUID().toString()));statuses.add(200);}catch(Problem p){statuses.add(p.status);}catch(Exception e){throw new RuntimeException(e);}}));go.countDown();for(var job:jobs)job.get(5,TimeUnit.SECONDS);
                ok(Collections.frequency(new ArrayList<>(statuses),200)==1&&statuses.contains(409),"concurrent_same_space_write_only_one_admission");
                ok(admin.queryForObject("SELECT write_attempts FROM demo_space WHERE id=?",Integer.class,a.id())==60,"concurrent_total_attempts_never_exceed_sixty");
            }finally{for(var lease:leases)d.leave(lease);workers.shutdownNow();}
            denied(429,"demo_quota_exceeded",()->enter(a,true,UUID.randomUUID().toString()),"next_key_after_total_quota_rejected");
            Stage6Fixture.resetIndependentWindows(d);long minute=d.now().getEpochSecond()/60;
            admin.update("UPDATE demo_control SET read_window=?,read_used=? WHERE id=1",minute,d.globalRead-1);var last=enter(other,false,null);d.leave(last);
            denied(429,"demo_rate_limited",()->enter(other,false,null),"global_read_rate_last_then_denial");
            ok(admin.queryForObject("SELECT read_used FROM demo_control WHERE id=1",Integer.class)==d.globalRead,"global_read_counter_does_not_exceed_limit");
            Stage6Fixture.resetIndependentWindows(d);minute=d.now().getEpochSecond()/60;
            admin.update("UPDATE demo_control SET write_window=?,write_used=? WHERE id=1",minute,d.globalWrite-1);last=enter(other,true,UUID.randomUUID().toString());d.leave(last);
            denied(429,"demo_rate_limited",()->enter(other,true,UUID.randomUUID().toString()),"global_write_rate_last_then_denial");
            ok(admin.queryForObject("SELECT write_used FROM demo_control WHERE id=1",Integer.class)==d.globalWrite,"global_write_counter_does_not_exceed_limit");
            Stage6Fixture.resetIndependentWindows(d);for(int i=0;i<d.provisionRate;i++)b.binding(owner(),true);
            denied(429,"demo_rate_limited",()->b.binding(owner(),true),"global_generation_provision_rate_boundary");
            Stage6Fixture.resetIndependentWindows(d);var before=admin.queryForMap("SELECT last_seen_at,hard_expires_at FROM demo_space WHERE id=?",a.id());b.request(control(a),"status");var after=admin.queryForMap("SELECT last_seen_at,hard_expires_at FROM demo_space WHERE id=?",a.id());ok(before.equals(after),"status_does_not_extend_idle_or_hard_deadline");
            admin.update("UPDATE demo_space SET last_seen_at=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6)) WHERE id=?",-d.idle-1,a.id());
            denied(410,"demo_expired",()->enter(a,false,null),"idle_expiry_rejects_current_domain_session");d.tick();
            ok("DELETED".equals(((Map<?,?>)b.request(control(a),"status").get("space")).get("state")),"expired_space_drains_to_deleted");
            // A capacity-failed binding keeps its original timestamp/context when a slot becomes available.
            Stage6Fixture.resetIndependentWindows(d);Space recovered=new Space(capacity,b.request(capacity,"open"));
            ok(recovered.response.get("contextId").equals(pending.get("contextId"))&&recovered.response.get("issuedAt").equals(pending.get("issuedAt")),"capacity_retry_uses_original_binding_no_new_generation");close(recovered);
            admin.update("UPDATE demo_space SET hard_expires_at=TIMESTAMPADD(SECOND,-1,UTC_TIMESTAMP(6)) WHERE id=?",other.id());
            denied(410,"demo_expired",()->enter(other,false,null),"hard_expiry_rejects_current_domain_session");d.tick();
            ok(admin.queryForObject("SELECT COUNT(*) FROM demo_space WHERE state<>'DELETED'",Long.class)==0,"all_admission_test_spaces_deleted");
            System.out.println(JSON.writeValueAsString(Map.of("status","PASS","scope","formal-stage6-DB-admission-subset-not-throughput","checks",names,"domainBusinessMutations",0,"windowResetsForIndependentCases",true,"operatingChanges",0)));
        }finally{
            for(JsonNode owner:owners)try{Stage6Fixture.resetIndependentWindows(d);var row=b.recover(JSON.createObjectNode().put("ownerKey",owner.path("ownerKey").asText()));b.request(JSON.createObjectNode().put("ownerKey",owner.path("ownerKey").asText()).put("contextId",row.get("contextId").toString()),"close");}catch(Exception ignored){}
            d.tick();b.stop();d.stop();
        }
    }
}
