package dev.portfolio.mes;

import com.fasterxml.jackson.databind.*;
import com.zaxxer.hikari.*;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.ContentCachingResponseWrapper;
import java.nio.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Local implementation gate. No public deployment configuration is supplied here. */
@Service final class DemoService {
 final JdbcTemplate main; final PlatformTransactionManager manager; final ObjectMapper json;
 final boolean enabled; final String secret,epoch; final HikariDataSource pool;
 final JdbcTemplate db; final TransactionTemplate tx; final FileChannel journal; final FileLock journalLock;
 final Set<String> retired=ConcurrentHashMap.newKeySet(); final ConcurrentMap<String,Lease> running=new ConcurrentHashMap<>();
 final ScheduledExecutorService timer; final int ttl,idle,maxSpaces,maxWrites,readRate,writeRate,globalRead,globalWrite,provisionRate,maxFlight,maxWriteFlight,pdfRate,globalPdf,leaseSeconds,maxLease;
 static final ThreadLocal<Lease> CURRENT=new ThreadLocal<>();
 static final ThreadLocal<Boolean> REPLAYED=ThreadLocal.withInitial(()->false);
 record Denial(int status,String code){}
 record Lease(String id,String space,String scope,String user,String actor,String sessionHash,String key,String fingerprint,boolean write,boolean taskCached,String method,String path,byte[] body,String ifMatch,long begun){}
 static String env(String k){return System.getenv(k);}
 static int setting(String key,int fallback,int lo,int hi){String s=env(key);int v=s==null?fallback:Integer.parseInt(s);if(v<lo||v>hi)throw new IllegalStateException("invalid_demo_limit");return v;}
 DemoService(JdbcTemplate main,PlatformTransactionManager manager,ObjectMapper json)throws Exception{
  this.main=main;this.manager=manager;this.json=json;secret=env("DEMO_GATEWAY_TOKEN");enabled=secret!=null;
  ttl=setting("DEMO_TTL_SECONDS",1800,60,3600);idle=setting("DEMO_IDLE_SECONDS",600,30,1800);maxSpaces=setting("DEMO_MAX_SPACES",4,1,12);maxWrites=setting("DEMO_MAX_WRITES",60,1,200);
  readRate=setting("DEMO_READS_PER_MINUTE",120,6,600);writeRate=setting("DEMO_WRITES_PER_MINUTE",12,1,60);globalRead=setting("DEMO_GLOBAL_READS_PER_MINUTE",360,12,1200);globalWrite=setting("DEMO_GLOBAL_WRITES_PER_MINUTE",30,1,120);provisionRate=setting("DEMO_PROVISION_PER_MINUTE",4,1,12);maxFlight=setting("DEMO_MAX_INFLIGHT",4,1,8);maxWriteFlight=setting("DEMO_MAX_WRITE_INFLIGHT",2,1,4);pdfRate=setting("DEMO_PDF_PER_MINUTE",4,1,12);globalPdf=setting("DEMO_GLOBAL_PDF_PER_MINUTE",6,1,12);leaseSeconds=setting("DEMO_LEASE_SECONDS",30,15,60);maxLease=setting("DEMO_MAX_LEASE_SECONDS",90,30,120);
  if(!enabled){epoch=null;pool=null;db=null;tx=null;journal=null;journalLock=null;timer=null;return;}
  if(!secret.matches("[A-Za-z0-9_-]{43}"))throw new IllegalStateException("invalid_demo_gateway");
  epoch=UUID.fromString(Objects.requireNonNull(env("DEMO_EPOCH"))).toString();
  Path dir=Path.of(Objects.requireNonNull(env("DEMO_PRIVATE_DIR"))).toRealPath(),file=dir.resolve("demo-retired.private.journal");
  if(!Files.isRegularFile(file)||Files.isSymbolicLink(file))throw new IllegalStateException("demo_retirement_fence_missing");
  journal=FileChannel.open(file,StandardOpenOption.READ,StandardOpenOption.WRITE);journalLock=journal.tryLock();if(journalLock==null)throw new IllegalStateException("single_demo_instance_required");
  if(journal.size()>5*1024*1024)throw new IllegalStateException("demo_retirement_fence_too_large");ByteBuffer journalBytes=ByteBuffer.allocate((int)journal.size());journal.position(0);while(journalBytes.hasRemaining()&&journal.read(journalBytes)>0){}String journalText=new String(journalBytes.array(),StandardCharsets.US_ASCII);if(!journalText.isEmpty()&&!journalText.endsWith("\n"))throw new IllegalStateException("demo_retirement_fence_partial");for(String line:journalText.split("\n")){if(line.isEmpty())continue;if(!line.matches("[0-9a-f-]{36}:[0-9a-f-]{36}"))throw new IllegalStateException("demo_retirement_fence_invalid");retired.add(line);}
  HikariConfig c=new HikariConfig();c.setJdbcUrl(DemoModel.dbUrl());c.setUsername(Objects.requireNonNull(env("DEMO_DB_USER")));c.setPassword(Objects.requireNonNull(env("DEMO_DB_PASSWORD")));c.setMaximumPoolSize(1);c.setMinimumIdle(0);c.setConnectionTimeout(1500);c.setValidationTimeout(1000);c.setConnectionInitSql("SET SESSION innodb_lock_wait_timeout=2");c.setPoolName("demo-maintenance");pool=new HikariDataSource(c);db=new JdbcTemplate(pool);db.setQueryTimeout(3);tx=new TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(pool));tx.setTimeout(5);tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
  timer=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"demo-drain-cleanup");t.setDaemon(true);return t;});timer.scheduleWithFixedDelay(this::tick,1,5,TimeUnit.SECONDS);
 }
 static String sha(String s){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException();}}
 String token(String space,String actor){try{Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.US_ASCII),"HmacSHA256"));return Base64.getUrlEncoder().withoutPadding().encodeToString(m.doFinal(("demo-session-v1|"+epoch+"|"+space+"|"+actor).getBytes(StandardCharsets.US_ASCII)));}catch(Exception e){throw new IllegalStateException();}}
 void gateway(String authorization){if(!enabled)throw new Problem(503,"demo_unavailable");if(authorization==null||!authorization.startsWith("Bearer ")||!MessageDigest.isEqual(sha(secret).getBytes(StandardCharsets.US_ASCII),sha(authorization.substring(7)).getBytes(StandardCharsets.US_ASCII)))throw new Problem(401,"demo_gateway_unauthorized");}
 static Instant time(Object x){return x instanceof Timestamp t?t.toInstant():x instanceof LocalDateTime t?t.toInstant(ZoneOffset.UTC):Instant.parse(x.toString());}
 Instant now(){return time(db.queryForObject("SELECT UTC_TIMESTAMP(6)",Timestamp.class));}
 static long number(Map<String,Object> r,String k){return ((Number)r.get(k)).longValue();}
 void fields(JsonNode b,boolean actor){if(b==null||!b.isObject())throw Problem.bad();Set<String> allowed=actor?Set.of("visitorKey","issuedAt","actorKey"):Set.of("visitorKey","issuedAt");b.fieldNames().forEachRemaining(k->{if(!allowed.contains(k))throw Problem.bad();});if(!b.path("visitorKey").isTextual()||!b.path("visitorKey").asText().matches("[A-Za-z0-9_-]{43}")||!b.path("issuedAt").isTextual())throw Problem.bad();}
 Instant issued(JsonNode b){try{Instant t=Instant.parse(b.path("issuedAt").asText());if(t.getNano()%1000000!=0)throw Problem.bad();return t;}catch(Exception e){throw Problem.bad();}}
 Map<String,Object> control(){return db.queryForMap("SELECT * FROM demo_control WHERE id=1 FOR UPDATE");}
 Map<String,Object> space(String hash){var r=db.queryForList("SELECT * FROM demo_space WHERE visitor_hash=? FOR UPDATE",hash);return r.isEmpty()?null:r.getFirst();}
 boolean fenced(Map<String,Object> s){return !epoch.equals(s.get("epoch"))||retired.contains(s.get("epoch")+":"+s.get("id"));}
 boolean expired(Map<String,Object> s,Instant n){return !n.isBefore(time(s.get("hard_expires_at")))||!n.isBefore(time(s.get("last_seen_at")).plusSeconds(idle));}
 synchronized void retire(Map<String,Object> s){String line=s.get("epoch")+":"+s.get("id");if(retired.contains(line))return;try{if(journal.size()>5*1024*1024)throw new IllegalStateException();journal.position(journal.size());ByteBuffer b=StandardCharsets.US_ASCII.encode(line+"\n");while(b.hasRemaining())journal.write(b);journal.force(true);retired.add(line);}catch(Exception e){throw new Problem(503,"demo_unavailable");}}
 void drain(Map<String,Object> s){retire(s);if("ACTIVE".equals(s.get("state")))db.update("UPDATE demo_space SET state='DRAINING' WHERE id=?",s.get("id"));s.put("state","DRAINING");}
 void rate(Map<String,Object> row,String table,String where,Object id,String prefix,int limit,long minute){long window=number(row,prefix+"_window"),used=window==minute?number(row,prefix+"_used"):0;if(used>=limit)throw new Problem(429,"demo_rate_limited");db.update("UPDATE "+table+" SET "+prefix+"_window=?,"+prefix+"_used=? WHERE "+where,minute,used+1,id);row.put(prefix+"_window",minute);row.put(prefix+"_used",used+1);}
 void admitControl(JsonNode b,boolean resolve){tx.execute(st->{var g=control();Instant n=now();long minute=n.getEpochSecond()/60;rate(g,"demo_control","id=?",1,"read",globalRead,minute);if(resolve&&b!=null&&b.path("visitorKey").isTextual()&&db.queryForObject("SELECT COUNT(*) FROM demo_space WHERE visitor_hash=?",Long.class,sha(b.path("visitorKey").asText()))==0)rate(g,"demo_control","id=?",1,"provision",provisionRate,minute);return null;});}
 Map<String,Object> resolve(JsonNode b){fields(b,true);Instant issue=issued(b);String hash=sha(b.path("visitorKey").asText()),actor=b.path("actorKey").asText();if(!DemoModel.roles().containsKey(actor))throw Problem.bad();
  Map<String,Object> result=tx.execute(st->{var g=control();Instant n=now();long minute=n.getEpochSecond()/60;var s=space(hash);
   if(s==null){if(issue.isAfter(n.plusSeconds(30)))throw Problem.bad();if(!n.isBefore(issue.plusSeconds(ttl)))throw new Problem(410,"demo_expired");if(retired.size()>=50000||db.queryForObject("SELECT COUNT(*) FROM demo_space WHERE state<>'DELETED'",Long.class)>=maxSpaces)throw new Problem(503,"demo_capacity");String id=UUID.randomUUID().toString(),scope=UUID.randomUUID().toString();db.update("INSERT INTO demo_space(id,visitor_hash,scope_id,epoch,issued_at,created_at,hard_expires_at,last_seen_at,state) VALUES(?,?,?,?,?,UTC_TIMESTAMP(6),?,UTC_TIMESTAMP(6),'ACTIVE')",id,hash,scope,epoch,Timestamp.from(issue),Timestamp.from(issue.plusSeconds(ttl)));DemoModel.seed(this,id,scope,issue.plusSeconds(ttl));s=space(hash);}
   if(!issue.equals(time(s.get("issued_at"))))throw new Problem(409,"demo_context_changed");if(!"ACTIVE".equals(s.get("state"))||fenced(s)||expired(s,n)){if(!"DELETED".equals(s.get("state")))drain(s);return Map.of("rejected",true,"code",expired(s,n)?"demo_expired":"demo_closed");}
   db.update("UPDATE demo_space SET last_seen_at=UTC_TIMESTAMP(6) WHERE id=?",s.get("id"));s.put("last_seen_at",Timestamp.from(n));return view(s,actor,true,n);});
  if(result.containsKey("rejected"))throw new Problem(410,result.get("code").toString());return result;
 }
 Map<String,Object> status(JsonNode b,boolean close){fields(b,false);Instant issue=issued(b);return tx.execute(st->{var g=control();Instant n=now();var s=space(sha(b.path("visitorKey").asText()));if(s==null)throw new Problem(404,"demo_not_found");if(!issue.equals(time(s.get("issued_at"))))throw new Problem(409,"demo_context_changed");if(!"DELETED".equals(s.get("state"))&&(close||fenced(s)||expired(s,n)))drain(s);return view(s,null,false,n);});}
 Map<String,Object> limits(){Map<String,Object> m=new LinkedHashMap<>();String[] keys={"activeSpaces","hardTtlSeconds","idleTtlSeconds","totalWriteAttempts","visitorReadsPerMinute","visitorWritesPerMinute","globalReadsPerMinute","globalWritesPerMinute","globalProvisionPerMinute","globalInFlight","globalWriteInFlight","visitorWriteInFlight","visitorPdfPerMinute","globalPdfPerMinute","leaseSeconds","maxLeaseSeconds"};int[] v={maxSpaces,ttl,idle,maxWrites,readRate,writeRate,globalRead,globalWrite,provisionRate,maxFlight,maxWriteFlight,1,pdfRate,globalPdf,leaseSeconds,maxLease};for(int i=0;i<v.length;i++)m.put(keys[i],v[i]);return m;}
 Map<String,Object> view(Map<String,Object> s,String actor,boolean session,Instant n){Map<String,Object> m=new LinkedHashMap<>();String id=s.get("id").toString();m.put("spaceId",id);m.put("generation",id);m.put("scopeId",s.get("scope_id"));m.put("projectId",DemoModel.task()?s.get("scope_id"):null);m.put("organizationId",DemoModel.task()?null:s.get("scope_id"));m.put("state",s.get("state"));m.put("createdAt",time(s.get("created_at")).toString());m.put("expiresAt",time(s.get("hard_expires_at")).toString());Instant end=time(s.get("last_seen_at")).plusSeconds(idle),hard=time(s.get("hard_expires_at"));m.put("idleExpiresAt",(end.isBefore(hard)?end:hard).toString());m.put("serverNow",n.toString());m.put("actorKey",actor);m.put("role",actor==null?null:DemoModel.roles().get(actor));m.put("actors",db.queryForList("SELECT actor_key `key`,role,display_name displayName FROM demo_actor WHERE space_id=? ORDER BY actor_key",id));m.put("limits",limits());long minute=n.getEpochSecond()/60;m.put("usage",Map.of("writeAttempts",number(s,"write_attempts"),"readsThisMinute",number(s,"read_window")==minute?number(s,"read_used"):0,"writesThisMinute",number(s,"write_window")==minute?number(s,"write_used"):0,"pdfThisMinute",number(s,"pdf_window")==minute?number(s,"pdf_used"):0));m.put("sessionToken",session?token(id,actor):null);return m;}
 Lease enter(String authorization,String method,String path,byte[] body,String match,String key){if(!enabled||authorization==null||!authorization.startsWith("Bearer "))return null;String hash=sha(authorization.substring(7));
  var identities=db.queryForList("SELECT a.*,s.token_hash FROM app_session s JOIN demo_actor a ON a.user_id=s.user_id WHERE s.token_hash=?",hash);if(identities.isEmpty())return null;var identity=identities.getFirst();boolean write=!Set.of("GET","HEAD","OPTIONS").contains(method),pdf=path.endsWith("/report.pdf");if(write&&(key==null||!key.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")))throw new Problem(400,"demo_key_required");String fingerprint=sha(method+"|"+path+"|"+Objects.toString(match,"")+"|"+Base64.getEncoder().encodeToString(body));
  Object result=tx.execute(st->{try{var g=control();Instant n=now();long minute=n.getEpochSecond()/60;var s=db.queryForMap("SELECT * FROM demo_space WHERE id=? FOR UPDATE",identity.get("space_id"));if(!"ACTIVE".equals(s.get("state"))||fenced(s)||expired(s,n)){if(!"DELETED".equals(s.get("state")))drain(s);return expired(s,n)?"demo_expired":"demo_closed";}
   db.update("DELETE FROM demo_lease WHERE expires_at<=UTC_TIMESTAMP(6)");if(db.queryForObject("SELECT COUNT(*) FROM demo_lease",Long.class)>=maxFlight)throw new Problem(409,"demo_request_busy");if(write&&(db.queryForObject("SELECT COUNT(*) FROM demo_lease WHERE is_write=TRUE",Long.class)>=maxWriteFlight||db.queryForObject("SELECT COUNT(*) FROM demo_lease WHERE space_id=? AND is_write=TRUE",Long.class,s.get("id"))>0))throw new Problem(409,"demo_request_busy");
   rate(g,"demo_control","id=?",1,write?"write":"read",write?globalWrite:globalRead,minute);rate(s,"demo_space","id=?",s.get("id"),write?"write":"read",write?writeRate:readRate,minute);if(pdf){rate(g,"demo_control","id=?",1,"pdf",globalPdf,minute);rate(s,"demo_space","id=?",s.get("id"),"pdf",pdfRate,minute);}
   if(write){var previous=db.queryForList("SELECT request_sha FROM demo_request WHERE space_id=? AND actor_id=? AND request_key=?",s.get("id"),identity.get("user_id"),key);if(previous.isEmpty()){if(number(s,"write_attempts")>=maxWrites)throw new Problem(429,"demo_quota_exceeded");db.update("INSERT INTO demo_request(space_id,actor_id,request_key,request_sha,created_at) VALUES(?,?,?,?,UTC_TIMESTAMP(6))",s.get("id"),identity.get("user_id"),key,fingerprint);db.update("UPDATE demo_space SET write_attempts=write_attempts+1 WHERE id=?",s.get("id"));}else if(!fingerprint.equals(previous.getFirst().get("request_sha")))throw new Problem(409,"idempotency_conflict");}
   String id=UUID.randomUUID().toString();db.update("INSERT INTO demo_lease(id,space_id,is_write,created_at,expires_at) VALUES(?,?,?,UTC_TIMESTAMP(6),TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6)))",id,s.get("id"),write,leaseSeconds);db.update("UPDATE demo_space SET last_seen_at=UTC_TIMESTAMP(6) WHERE id=?",s.get("id"));return new Lease(id,s.get("id").toString(),s.get("scope_id").toString(),identity.get("user_id").toString(),identity.get("actor_key").toString(),hash,key,fingerprint,write,DemoModel.task()&&write&&!path.endsWith("/restore")&&!method.equals("DELETE"),method,path,body,match,System.nanoTime());}catch(Problem denied){return new Denial(denied.status,denied.code);}});
  if(result instanceof Denial denied)throw new Problem(denied.status,denied.code);if(result instanceof String code)throw new Problem(410,code);Lease lease=(Lease)result;running.put(lease.id,lease);CURRENT.set(lease);return lease;
 }
 void fencedWrite(Lease lease,HttpServletResponse response,Checked work)throws Exception{DefaultTransactionDefinition def=new DefaultTransactionDefinition();def.setTimeout(10);def.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);TransactionStatus st=manager.getTransaction(def);try{var s=main.queryForMap("SELECT * FROM demo_space WHERE id=? FOR UPDATE",lease.space);Instant n=time(main.queryForObject("SELECT UTC_TIMESTAMP(6)",Timestamp.class));if(!"ACTIVE".equals(s.get("state"))||fenced(s)||expired(s,n))throw new Problem(410,"demo_expired");work.run();if(response.getStatus()>=400||st.isRollbackOnly())manager.rollback(st);else try{manager.commit(st);}catch(TransactionException commitFailure){throw new Problem(503,"outcome_unknown");}}catch(Exception e){if(!st.isCompleted())try{manager.rollback(st);}catch(Exception ignored){}throw e;}}
 interface Checked{void run()throws Exception;}
 void leave(Lease lease){CURRENT.remove();REPLAYED.remove();if(lease==null)return;running.remove(lease.id);try{db.update("DELETE FROM demo_lease WHERE id=?",lease.id);}catch(Exception ignored){/* bounded persistent lease expires; no false success log */}}
 synchronized void tick(){if(!enabled)return;try{for(var l:running.values()){if(System.nanoTime()-l.begun>TimeUnit.SECONDS.toNanos(maxLease))continue;db.update("UPDATE demo_lease SET expires_at=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6)) WHERE id=?",leaseSeconds,l.id);}for(int i=0;i<2;i++){Boolean cleaned=tx.execute(st->{control();Instant n=now();var candidates=db.queryForList("SELECT * FROM demo_space WHERE state='DRAINING' OR(state='ACTIVE' AND(hard_expires_at<=UTC_TIMESTAMP(6) OR last_seen_at<=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6)))) ORDER BY created_at LIMIT 1 FOR UPDATE",-idle);if(candidates.isEmpty())return false;var s=candidates.getFirst();drain(s);db.update("DELETE FROM demo_lease WHERE expires_at<=UTC_TIMESTAMP(6)");if(db.queryForObject("SELECT COUNT(*) FROM demo_lease WHERE space_id=?",Long.class,s.get("id"))>0)return false;
     // Same demo_space row is held first by every visitor domain-write transaction.
     DemoModel.clean(this,s.get("id").toString(),s.get("scope_id").toString());db.update("UPDATE demo_space SET state='DELETED',deleted_at=UTC_TIMESTAMP(6) WHERE id=?",s.get("id"));return true;});if(!Boolean.TRUE.equals(cleaned))break;}
   tx.execute(st->{control();for(var s:db.queryForList("SELECT * FROM demo_space WHERE state='DELETED' AND hard_expires_at<TIMESTAMPADD(HOUR,-1,UTC_TIMESTAMP(6)) LIMIT 8 FOR UPDATE"))if(fenced(s))db.update("DELETE FROM demo_space WHERE id=?",s.get("id"));return null;});
  }catch(Exception ignored){/* fail-closed retirement fence retained; next bounded sweep retries */}}
 @PreDestroy void stop()throws Exception{if(!enabled)return;timer.shutdownNow();pool.close();journalLock.release();journal.close();}
}

@RestController final class DemoController{
 final DemoService demo;DemoController(DemoService demo){this.demo=demo;}
 @PostMapping("/api/v1/demo/spaces") Object resolve(HttpServletRequest r,@RequestBody JsonNode b){demo.gateway(r.getHeader("Authorization"));demo.admitControl(b,true);return demo.resolve(b);}
 @PostMapping("/api/v1/demo/spaces/status") Object status(HttpServletRequest r,@RequestBody JsonNode b){demo.gateway(r.getHeader("Authorization"));demo.admitControl(b,false);return demo.status(b,false);}
 @PostMapping("/api/v1/demo/spaces/close") Object close(HttpServletRequest r,HttpServletResponse response,@RequestBody JsonNode b){demo.gateway(r.getHeader("Authorization"));demo.admitControl(b,false);var result=demo.status(b,true);response.setStatus(202);return result;}
}
