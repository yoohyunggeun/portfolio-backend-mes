package dev.portfolio.mes;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import javax.sql.DataSource;
import java.sql.*;
import java.nio.file.*;
import java.nio.channels.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;

/** Selected concurrency acceptance cases, on one new disposable tenant. No schema/trigger change. */
public final class Stage6ConcurrencyAcceptanceChecks {
    static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules()
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    static final List<String> TABLES=List.of("organization","app_user","membership","app_session","resource_identity","item","inventory","production_order","material_line","stock_journal","resource_event","production_result","idempotency_record","deletion_receipt");
    static final Path OWNED = Path.of("evidence/stage6-concurrency-owned.safe.json");
    static final List<String> checks = new ArrayList<>();
    static JdbcTemplate root, main;
    static DataSource adminSource;
    static DemoService demo;
    static MesService service;
    static MesService.Actor admin, operator;
    static ObjectNode checkpoint;
    static String fixture, space, scope;
    static boolean cleaned, checkpointAccepted;
    static long purgeBlockedMillis;
    record Outcome(int status, Object result) {}
    interface Checked { void run() throws Exception; }
    static void ok(boolean value, String label) { if (!value) throw new AssertionError(label); checks.add(label); }
    static String id() { return UUID.randomUUID().toString(); }
    static ObjectNode object(String... fields) { var out=JSON.createObjectNode();for(int i=0;i<fields.length;i+=2)out.put(fields[i],fields[i+1]);return out; }
    static void regular(Path path) { for(Path at=path.toAbsolutePath();at!=null;at=at.getParent())if(Files.isSymbolicLink(at))throw new IllegalStateException("symlink_rejected"); }
    static void save() throws Exception {
        regular(OWNED);Path temp=Files.createTempFile(OWNED.getParent(),"concurrency-owned-",".tmp");
        try { Files.write(temp,JSON.writeValueAsBytes(checkpoint));try(var channel=FileChannel.open(temp,StandardOpenOption.WRITE)){channel.force(true);}
            Files.move(temp,OWNED,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }
    static void phase(String name,String status) throws Exception {
        if(!name.matches("[A-Z_]{1,80}")||!status.matches("[A-Z_]{1,40}"))throw new IllegalStateException("fixed_progress_label_required");
        if(checkpointAccepted){checkpoint.put("phase",name);save();}
        var progress=new LinkedHashMap<String,Object>();progress.put("status",status);progress.put("phase",name);
        progress.put("fixtureId",fixture);progress.put("checks",checks.size());progress.put("cases",List.copyOf(checks));
        progress.put("recordedAt",Instant.now().toString());progress.put("scope","selected native concurrency cases; no HTTP/PDF or whole campaign claim");
        String encoded=JSON.writerWithDefaultPrettyPrinter().writeValueAsString(progress);
        Files.writeString(Path.of("evidence/stage6-concurrency-progress.safe.json"),encoded);
        Path immutable=Path.of("evidence/stage6-concurrency-phase-"+name+"-"+status+".safe.json");regular(immutable);
        if(!Files.exists(immutable))Files.writeString(immutable,encoded,StandardOpenOption.CREATE_NEW);
    }
    static Object scalar(Object v) {
        if(v instanceof byte[] b)return HexFormat.of().formatHex(b);
        if(v instanceof Timestamp t)return t.toInstant().toString();
        if(v instanceof java.time.LocalDateTime t)return t.toString();
        if(v instanceof java.math.BigDecimal n)return n.toPlainString();return v;
    }
    static String projection() throws Exception {
        var all=new LinkedHashMap<String,List<String>>();
        for(String table:TABLES){var rows=new ArrayList<String>();for(var raw:root.queryForList("SELECT * FROM "+table)){
            var normalized=new TreeMap<String,Object>();raw.forEach((k,v)->normalized.put(k,scalar(v)));rows.add(JSON.writeValueAsString(normalized));
        }Collections.sort(rows);all.put(table,rows);}
        return MesService.sha(JSON.writeValueAsString(all));
    }
    static void cleanup() throws Exception {
        if(!checkpointAccepted||checkpoint==null||!checkpoint.has("visitorHash"))return;
        String hash=checkpoint.path("visitorHash").asText();if(!hash.matches("[a-f0-9]{64}"))throw new IllegalStateException("owned_hash_required");
        var rows=demo.db.queryForList("SELECT id,scope_id,state FROM demo_space WHERE visitor_hash=?",hash);
        if(rows.isEmpty()){checkpoint.put("state","NO_ROW_OBSERVED");save();cleaned=true;return;}
        ok(rows.size()==1,"cleanup_unique_owned_generation");var row=rows.getFirst();String found=row.get("id").toString(),org=row.get("scope_id").toString();
        ok((space==null||space.equals(found))&&(scope==null||scope.equals(org)),"cleanup_exact_owned_space_scope");
        space=found;scope=org;MesService.uuid(space);MesService.uuid(scope);checkpoint.put("spaceId",space).put("scopeId",scope);save();
        demo.tx.execute(tx->{demo.control();var current=demo.db.queryForMap("SELECT * FROM demo_space WHERE id=? AND scope_id=? FOR UPDATE",space,scope);
            if(!"DELETED".equals(current.get("state")))demo.drain(current);return null;});demo.tick();
        ok("DELETED".equals(root.queryForObject("SELECT state FROM demo_space WHERE id=?",String.class,space)),"owned_tenant_deleted");
        checkpoint.put("state","DELETED");save();cleaned=true;
    }



    enum Fault { NONE, SECOND_JOURNAL, RESULT_INSERT, PURGE_RESPONSE_INSERT }
    static volatile Fault fault=Fault.NONE;
    static final java.util.concurrent.atomic.AtomicInteger journalAttempts=new java.util.concurrent.atomic.AtomicInteger(),resultFaults=new java.util.concurrent.atomic.AtomicInteger(),responseFaults=new java.util.concurrent.atomic.AtomicInteger();
    static String material1,material2,product;
    static MesService.Reply cmd(MesService.Actor who,String key,String method,String path,String tag,JsonNode body,String role,java.util.function.Function<MesService.Actor,MesService.Reply> call){return service.command(who,key,method,path,tag,body,role,call);}
    static String resource(MesService.Reply r){return r.body().get("id").toString();}
    static long count(String sql,Object...args){return root.queryForObject(sql,Long.class,args);}
    static long stock(String item,String column){if(!Set.of("on_hand","reserved").contains(column))throw new IllegalArgumentException();return root.queryForObject("SELECT "+column+" FROM inventory WHERE organization_id=? AND item_id=?",Long.class,scope,item);}
    static void receipt(String item,int quantity){var b=JSON.createObjectNode().put("quantity",quantity);cmd(admin,id(),"POST","/api/v1/items/"+item+"/receipts",null,b,"MANAGER",a->service.receipt(a,item,b));}
    static ObjectNode orderBody(int planned,String...materials){var body=object("reference","자기 생산 경합 검증","productId",product);body.put("plannedQuantity",planned);var lines=body.putArray("materials");for(String m:materials)lines.addObject().put("materialId",m).put("quantityPerUnit",1);return body;}
    static MesService.Reply order(MesService.Actor who,int planned,String...materials)throws Exception{var body=orderBody(planned,materials);var reply=cmd(who,id(),"POST","/api/v1/production-orders",null,body,"WRITE",a->service.createOrder(a,body));((ArrayNode)checkpoint.get("orderIds")).add(resource(reply));save();return reply;}
    static MesService.Reply move(MesService.Actor who,MesService.Reply old,String target,String key){String rid=resource(old);var body=object("toStatus",target);return cmd(who,key,"POST","/api/v1/production-orders/"+rid+"/transitions",old.etag(),body,"WRITE",a->service.transition(a,rid,old.etag(),body));}
    static MesService.Reply complete(MesService.Actor who,MesService.Reply old,int good,int bad,String key){String rid=resource(old);var body=object("defectReason",bad>0?"자기 경합 검사 불량":"");body.put("goodQuantity",good).put("defectQuantity",bad);return cmd(who,key,"POST","/api/v1/production-orders/"+rid+"/complete",old.etag(),body,"WRITE",a->service.complete(a,rid,old.etag(),body));}
    static MesService.Reply archive(String type,MesService.Reply old){String rid=resource(old);var body=JSON.createObjectNode();return cmd(admin,id(),"POST","/api/v1/"+(type.equals("ORDER")?"production-orders":"items")+"/"+rid+"/archive",old.etag(),body,"MANAGER",a->service.archive(a,type,rid,old.etag(),body));}
    static MesService.Reply purge(MesService.Reply old,String key){String rid=resource(old);var body=JSON.createObjectNode();return cmd(admin,key,"DELETE","/api/v1/production-orders/"+rid,old.etag(),body,"MANAGER",a->service.purge(a,"ORDER",rid,old.etag(),body));}
    static List<Outcome> race(Callable<Object> left,Callable<Object> right)throws Exception{try(var pool=Executors.newFixedThreadPool(2)){var gate=new CountDownLatch(1);var futures=new ArrayList<Future<Outcome>>();for(var call:List.of(left,right))futures.add(pool.submit(()->{gate.await();try{return new Outcome(200,call.call());}catch(Problem p){return new Outcome(p.status,null);}}));gate.countDown();return List.of(futures.get(0).get(12,TimeUnit.SECONDS),futures.get(1).get(12,TimeUnit.SECONDS));}}
    static void rejected(int status,String label,Checked work)throws Exception{String before=projection();try{work.run();throw new AssertionError("expected_selected_rejection_missing");}catch(Problem e){ok(e.status==status,label);}ok(before.equals(projection()),label+"_all_fourteen_tables_exact");}
    static void invariants(String label){
        ok(count("SELECT COUNT(*) FROM inventory WHERE organization_id=? AND (on_hand<reserved OR reserved<0 OR on_hand>1000000000)",scope)==0,label+"_stock_bounds");
        ok(count("SELECT COUNT(*) FROM inventory b WHERE b.organization_id=? AND (b.on_hand<>(SELECT COALESCE(SUM(x.on_hand_delta),0) FROM stock_journal x WHERE x.organization_id=b.organization_id AND x.item_id=b.item_id) OR b.reserved<>(SELECT COALESCE(SUM(x.reserved_delta),0) FROM stock_journal x WHERE x.organization_id=b.organization_id AND x.item_id=b.item_id))",scope)==0,label+"_journal_exact");
        ok(count("SELECT COUNT(*) FROM inventory b WHERE b.organization_id=? AND b.reserved<>(SELECT COALESCE(SUM(l.required_quantity),0) FROM material_line l JOIN production_order o ON o.id=l.order_id AND o.organization_id=l.organization_id WHERE l.organization_id=b.organization_id AND l.material_id=b.item_id AND o.status='RELEASED')",scope)==0,label+"_reservation_distribution");
        ok(count("SELECT COUNT(*) FROM production_order o WHERE o.organization_id=? AND required_quantity_total<>(SELECT COALESCE(SUM(l.required_quantity),0) FROM material_line l WHERE l.organization_id=o.organization_id AND l.order_id=o.id)",scope)==0,label+"_required_total_exact");
        ok(count("SELECT COUNT(*) FROM production_result r JOIN production_order o ON o.id=r.order_id AND o.organization_id=r.organization_id WHERE r.organization_id=? AND (o.status<>'COMPLETED' OR o.product_id<>r.product_id OR o.planned_quantity<>r.planned_quantity OR o.good_quantity<>r.good_quantity OR o.defect_quantity<>r.defect_quantity)",scope)==0,label+"_result_header_exact");
        ok(count("SELECT COUNT(*) FROM inventory b WHERE b.organization_id=? AND b.kind='FINISHED' AND (b.reserved<>0 OR b.on_hand<>(SELECT COALESCE(SUM(r.good_quantity),0) FROM production_result r WHERE r.organization_id=b.organization_id AND r.product_id=b.item_id))",scope)==0,label+"_finished_good_result_exact");
    }
    static void run()throws Exception{
        ok(count("SELECT COUNT(*) FROM demo_space WHERE state<>'DELETED'")==0,"api_stopped_no_active_tenant");String baseline=projection();
        String visitor=Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.SecureRandom.getSeed(32));checkpoint=object("kind","MES_CONCURRENCY_ACCEPTANCE_OWNED_V1","fixtureId",fixture,"visitorHash",DemoService.sha(visitor),"state","PROVISIONING");checkpoint.putArray("itemIds");checkpoint.putArray("orderIds");checkpointAccepted=true;save();
        var request=object("visitorKey",visitor,"issuedAt",Instant.ofEpochMilli(System.currentTimeMillis()).toString(),"actorKey","managerA");var opened=demo.resolve(request);space=opened.get("spaceId").toString();scope=opened.get("scopeId").toString();checkpoint.put("spaceId",space).put("scopeId",scope).put("state","ACTIVE");save();admin=service.authenticate("Bearer "+opened.get("sessionToken"));var other=request.deepCopy();other.put("actorKey","operatorA");operator=service.authenticate("Bearer "+demo.resolve(other).get("sessionToken"));
        material1=root.queryForObject("SELECT id FROM item WHERE organization_id=? AND kind='MATERIAL'",String.class,scope);product=root.queryForObject("SELECT id FROM item WHERE organization_id=? AND kind='FINISHED'",String.class,scope);var body=object("code","RACE-M2","name","자기 두번째 자재","kind","MATERIAL");var m2=cmd(admin,id(),"POST","/api/v1/items",null,body,"MANAGER",a->service.createItem(a,body));material2=resource(m2);((ArrayNode)checkpoint.get("itemIds")).add(material2);save();receipt(material1,21);receipt(material2,5);
        var duplicate=orderBody(1,material1,material1);rejected(400,"duplicate_material_rejected",()->cmd(admin,id(),"POST","/api/v1/production-orders",null,duplicate,"WRITE",a->service.createOrder(a,duplicate)));var zero=orderBody(0,material1);rejected(400,"zero_plan_rejected",()->cmd(admin,id(),"POST","/api/v1/production-orders",null,zero,"WRITE",a->service.createOrder(a,zero)));
        phase("OWNED_PREREQUISITES","IN_PROGRESS");var first=order(admin,15,material1);var second=order(operator,15,material1);var release=race(()->move(admin,first,"RELEASED",id()),()->move(operator,second,"RELEASED",id()));ok(release.stream().filter(x->x.status()==200).count()==1&&release.stream().filter(x->x.status()==409).count()==1,"two_orders_release_single_material_winner");ok(stock(material1,"reserved")==15,"release_race_exact_reserved15");invariants("release_race");
        var winner=(MesService.Reply)release.stream().filter(x->x.status()==200).findFirst().orElseThrow().result();var startCancel=race(()->move(admin,winner,"IN_PROGRESS",id()),()->move(operator,winner,"CANCELLED",id()));ok(startCancel.stream().filter(x->x.status()==200).count()==1&&startCancel.stream().filter(x->x.status()==412).count()==1,"start_cancel_single_version_winner");var terminal=(MesService.Reply)startCancel.stream().filter(x->x.status()==200).findFirst().orElseThrow().result();if("IN_PROGRESS".equals(terminal.body().get("status")))complete(admin,terminal,0,15,id());ok(stock(material1,"reserved")==0,"start_cancel_no_stranded_reservation");invariants("start_cancel");
        var partial=move(admin,order(admin,5,material1,material2),"RELEASED",id());final var released=partial;String inputKey=id();journalAttempts.set(0);fault=Fault.SECOND_JOURNAL;
        try{rejected(503,"second_consume_journal_failure503",()->move(admin,released,"IN_PROGRESS",inputKey));}finally{fault=Fault.NONE;}ok(journalAttempts.get()==2,"first_consume_statement_executed_before_second_fault");partial=move(admin,released,"IN_PROGRESS",inputKey);ok(stock(material2,"on_hand")==0&&stock(material2,"reserved")==0,"same_input_key_consumes_second_material_once");invariants("consume_recovered");
        phase("CONSUME_ROLLBACK","IN_PROGRESS");final var started=partial;String beforeCap=projection();long originalHand=stock(product,"on_hand");
        try{ok(root.update("UPDATE inventory SET on_hand=1000000000 WHERE organization_id=? AND item_id=?",scope,product)==1,"owned_finished_capacity_injection_only");rejected(409,"finished_stock_capacity_failure409",()->complete(admin,started,3,2,id()));}
        finally{root.update("UPDATE inventory SET on_hand=? WHERE organization_id=? AND item_id=?",originalHand,scope,product);}ok(beforeCap.equals(projection()),"owned_capacity_injection_restored_exact");
        resultFaults.set(0);fault=Fault.RESULT_INSERT;String failedResultKey=id();try{rejected(503,"result_insert_after_product_delta_failure503",()->complete(admin,started,3,2,failedResultKey));}finally{fault=Fault.NONE;}ok(resultFaults.get()==1,"fixed_result_insert_fault_once");
        var completed=complete(admin,started,3,2,failedResultKey);var completedActor=admin;String completedKey=failedResultKey;ok(completed.status()==200&&count("SELECT COUNT(*) FROM production_result WHERE organization_id=? AND order_id=?",scope,resource(completed))==1&&stock(product,"on_hand")==3,"same_failed_result_key_recovers_once_good_stock3");String committed=projection();ok(complete(admin,started,3,2,completedKey).replay()&&committed.equals(projection()),"original_failed_result_key_replay_no_duplicate_effect");
        var duplicateReady=move(admin,move(admin,order(admin,1,material1),"RELEASED",id()),"IN_PROGRESS",id());var completion=race(()->complete(admin,duplicateReady,1,0,id()),()->complete(operator,duplicateReady,1,0,id()));ok(completion.stream().filter(x->x.status()==200).count()==1&&completion.stream().filter(x->x.status()==412).count()==1,"different_keys_complete_exact_one_result");ok(count("SELECT COUNT(*) FROM production_result WHERE organization_id=? AND order_id=?",scope,resource(duplicateReady))==1&&stock(product,"on_hand")==4,"concurrent_completion_unique_result_and_total_good_stock4");invariants("complete_recovered");
        phase("RESULT_ROLLBACK_AND_RACE","IN_PROGRESS");var archived=archive("ORDER",completed);String purgeKey=id();responseFaults.set(0);fault=Fault.PURGE_RESPONSE_INSERT;
        try{rejected(503,"purge_after_body_and_oldreply_scrub_response_failure503",()->purge(archived,purgeKey));}finally{fault=Fault.NONE;}ok(responseFaults.get()==1,"fixed_purge_response_insert_fault_once");var resultBefore=root.queryForMap("SELECT * FROM production_result WHERE organization_id=? AND order_id=?",scope,resource(completed));var deleted=purge(archived,purgeKey);ok(deleted.status()==200&&count("SELECT COUNT(*) FROM production_order WHERE organization_id=? AND id=?",scope,resource(completed))==0,"original_purge_key_removes_header");ok(resultBefore.equals(root.queryForMap("SELECT * FROM production_result WHERE organization_id=? AND order_id=?",scope,resource(completed))),"retained_numeric_result_all_columns_exact");ok(count("SELECT COUNT(*) FROM stock_journal WHERE organization_id=? AND order_id=?",scope,resource(completed))==5,"retained_own_reserve_consume_produce_journal5");
        var gone=complete(completedActor,started,3,2,completedKey);ok(gone.status()==410&&gone.body().keySet().equals(Set.of("id","deleted"))&&Boolean.TRUE.equals(gone.body().get("deleted")),"old_complete_reply_minimal410");ok(purge(archived,purgeKey).replay(),"original_purge_key_replay_once");invariants("purge_retains_numeric_result");
        var parent=race(()->archive("ITEM",m2),()->order(operator,1,material2));ok(parent.stream().filter(x->x.status()==200).count()==1&&parent.stream().filter(x->x.status()==409).count()==1,"zero_stock_parent_archive_new_bom_reference_one_winner");
        phase("PARENT_AND_PURGE_FAULT","IN_PROGRESS");cleanup();ok(baseline.equals(projection()),"original_fourteen_tables_exact_after_cleanup");phase("CLEANED","SELECTED_CASES_PASS");Files.writeString(Path.of("evidence/stage6-concurrency-acceptance.safe.json"),JSON.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("result","PASS","checks",checks.size(),"cases",checks,"newTenant",1,"newMaterialItems",1,"maximumNewOrders",5,"actualNewOrders",checkpoint.path("orderIds").size(),"ddlTriggersOrQuotaCounterInjection",false,"domainStockInjection","only own finished inventory at cap, finally exact restored; not rate/quota proof","scope","selected original MES races and rollback only; no full UI HTTP admission ACK or whole campaign claim")));
    }
    static DataSource bounded(DataSource source){return new AbstractDataSource(){public Connection getConnection()throws SQLException{Connection actual=source.getConnection();try(var s=actual.createStatement()){s.execute("SET SESSION innodb_lock_wait_timeout=2");}
        return (Connection)java.lang.reflect.Proxy.newProxyInstance(Connection.class.getClassLoader(),new Class[]{Connection.class},(proxy,method,args)->{try{Object answer=method.invoke(actual,args);if(method.getName().equals("prepareStatement")&&args!=null&&args[0] instanceof String sql&&answer instanceof PreparedStatement statement){String fixed=sql.stripLeading().toUpperCase(Locale.ROOT);if(fixed.startsWith("INSERT INTO STOCK_JOURNAL")||fixed.startsWith("INSERT INTO PRODUCTION_RESULT")||fixed.startsWith("INSERT INTO IDEMPOTENCY_RECORD"))return java.lang.reflect.Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(),new Class[]{PreparedStatement.class},(p,m,a)->{if(m.getName().equals("executeUpdate")){if(fault==Fault.SECOND_JOURNAL&&fixed.startsWith("INSERT INTO STOCK_JOURNAL")&&journalAttempts.incrementAndGet()==2)throw new SQLTransientException("owned_second_consume_fault","45000");if(fault==Fault.RESULT_INSERT&&fixed.startsWith("INSERT INTO PRODUCTION_RESULT")){resultFaults.incrementAndGet();throw new SQLTransientException("owned_result_insert_fault","45000");}if(fault==Fault.PURGE_RESPONSE_INSERT&&fixed.startsWith("INSERT INTO IDEMPOTENCY_RECORD")){responseFaults.incrementAndGet();throw new SQLTransientException("owned_purge_response_fault","45000");}}try{return m.invoke(statement,a);}catch(java.lang.reflect.InvocationTargetException e){throw e.getCause();}});}return answer;}catch(java.lang.reflect.InvocationTargetException e){throw e.getCause();}});
    }public Connection getConnection(String u,String p)throws SQLException{throw new SQLFeatureNotSupportedException();}};}
    public static void main(String[] args) throws Exception {
        boolean cleanupOnly=args.length==1&&"--cleanup-owned".equals(args[0]);if(!(args.length==0||cleanupOnly))throw new IllegalArgumentException("fixed_mode_only");
        Stage6Fixture.run();regular(OWNED);if(!cleanupOnly&&Files.exists(OWNED))throw new IllegalStateException("existing_checkpoint_cleanup_only");
        var runtime=bounded(Stage6Fixture.runtime());adminSource=Stage6Fixture.admin();root=new JdbcTemplate(adminSource);main=new JdbcTemplate(runtime);fixture=RuntimeConfig.value("FIXTURE_ID");
        var managerTx=new JdbcTransactionManager(runtime);demo=new DemoService(main,managerTx,JSON);demo.timer.shutdownNow();demo.timer.awaitTermination(3,TimeUnit.SECONDS);
        service=new MesService(main,managerTx,JSON);
        Path lockPath=Path.of("evidence/stage6-concurrency-owned.lock");regular(OWNED);regular(lockPath);try(var channel=FileChannel.open(lockPath,StandardOpenOption.CREATE,StandardOpenOption.WRITE);var lock=channel.tryLock()){
            if(lock==null)throw new IllegalStateException("single_owned_test_worker_required");
            try {if(cleanupOnly){if(!Files.isRegularFile(OWNED)||Files.size(OWNED)>65536)throw new IllegalStateException("bounded_owned_checkpoint_required");checkpoint=(ObjectNode)JSON.readTree(Files.readAllBytes(OWNED));
                    ok("MES_CONCURRENCY_ACCEPTANCE_OWNED_V1".equals(checkpoint.path("kind").asText())&&fixture.equals(checkpoint.path("fixtureId").asText()),"cleanup_same_fixed_fixture_checkpoint");
                    ok(checkpoint.path("visitorHash").asText().matches("[a-f0-9]{64}")&&checkpoint.path("itemIds").isArray()&&checkpoint.path("itemIds").size()<=1&&checkpoint.path("orderIds").isArray()&&checkpoint.path("orderIds").size()<=5,"cleanup_checkpoint_hash_and_bounded_ids");
                    checkpointAccepted=true;
                    space=checkpoint.path("spaceId").asText(null);scope=checkpoint.path("scopeId").asText(null);cleanup();System.out.println("MES_CONCURRENCY_OWNED_CLEANUP_ONLY");
                }else run();
            }catch(Throwable failure){String label=failure.getMessage()!=null&&failure.getMessage().matches("[a-z0-9_]{1,150}")?failure.getMessage():"private_details_suppressed";
                if(checkpointAccepted)try{phase(checkpoint.path("phase").asText("STOPPED"),"FAIL");}catch(Exception ignored){/* Preserve original failure; cleanup remains independent. */}
                System.err.println("MES_CONCURRENCY_STOP label="+label+" completedAssertions="+checks.size());throw new IllegalStateException("concurrency_acceptance_failed");
            }finally{try{if(!cleaned)cleanup();}finally{demo.stop();}}
        }
    }
}
