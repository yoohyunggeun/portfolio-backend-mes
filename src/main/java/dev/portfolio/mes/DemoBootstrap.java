package dev.portfolio.mes;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

/** Durable, gateway-only owner binding. Owner keys are computed by the verified BFF, never the browser. */
@Service final class DemoBootstrap {
    final DemoService demo;
    final FileChannel journal;
    final Map<String,String> latest=new java.util.concurrent.ConcurrentHashMap<>();
    final Map<String,String> previousEpoch=new java.util.concurrent.ConcurrentHashMap<>();
    boolean poisoned;
    DemoBootstrap(DemoService demo)throws Exception {
        this.demo=demo;
        if(!RuntimeConfig.production()){journal=null;return;}
        Path path=Path.of(DemoService.env("DEMO_PRIVATE_DIR")).resolve("demo-bootstrap.private.journal");
        RuntimeConfig.regular(path,5*1024*1024);
        journal=FileChannel.open(path,StandardOpenOption.READ,StandardOpenOption.WRITE);
        // DemoService already holds the directory's exclusive retirement journal lock for this process.
        ByteBuffer bytes=ByteBuffer.allocate((int)journal.size());
        while(bytes.hasRemaining()&&journal.read(bytes)>0){}
        String text=new String(bytes.array(),StandardCharsets.US_ASCII);
        if(!text.isEmpty()&&!text.endsWith("\n"))throw RuntimeConfig.fail();
        for(String line:text.split("\n")){
            if(line.isEmpty())continue;
            String[] p=line.split(":",-1);
            if(p.length!=6||!uuid(p[0])||!p[1].matches("[0-9a-f]{64}")||!uuid(p[2])||!p[3].matches("[0-9]{1,16}")||!(p[4].equals("-")||uuid(p[4]))||!(p[5].equals("-")||uuid(p[5])))throw RuntimeConfig.fail();
            if(p[0].equals(demo.epoch))latest.put(p[1],line);else previousEpoch.put(p[1],line);
        }
        if(latest.size()>50000)throw RuntimeConfig.fail();
        var rows=demo.db.queryForList("SELECT * FROM demo_bootstrap WHERE epoch=?",demo.epoch);
        if(rows.size()!=latest.size())throw RuntimeConfig.fail();
        for(var row:rows)verify(row);
    }
    static boolean uuid(String s){try{return UUID.fromString(s).toString().equals(s);}catch(Exception e){return false;}}
    static String issuedAt(Map<String,Object> row){return new java.time.format.DateTimeFormatterBuilder().appendInstant(3).toFormatter().format(DemoService.time(row.get("issued_at")));}
    void enabled(){if(journal==null)throw new Problem(404,"not_found");if(poisoned)throw new Problem(503,"demo_unavailable");}
    String line(Map<String,Object> row){return row.get("epoch")+":"+row.get("owner_hash")+":"+row.get("context_id")+":"+DemoService.time(row.get("issued_at")).toEpochMilli()+":"+Objects.toString(row.get("previous_context"),"-")+":"+Objects.toString(row.get("renewal_key"),"-");}
    synchronized void verify(Map<String,Object> row){if(!line(row).equals(latest.get(row.get("owner_hash").toString())))throw new Problem(503,"demo_unavailable");}
    synchronized void append(Map<String,Object> row){
        enabled();String line=line(row);byte[] bytes=(line+"\n").getBytes(StandardCharsets.US_ASCII);
        try{if(journal.size()+bytes.length>5*1024*1024)throw new IllegalStateException();journal.position(journal.size());ByteBuffer b=ByteBuffer.wrap(bytes);while(b.hasRemaining())journal.write(b);journal.force(true);latest.put(row.get("owner_hash").toString(),line);}
        catch(Exception e){poisoned=true;throw new Problem(503,"demo_unavailable");}
    }
    void fields(JsonNode b,String action){
        enabled();if(b==null||!b.isObject())throw Problem.bad();
        Set<String> allowed=action.equals("open")?Set.of("ownerKey","actorKey","expectedContextId","renewalKey"):Set.of("ownerKey","contextId");
        b.fieldNames().forEachRemaining(k->{if(!allowed.contains(k))throw Problem.bad();});
        if(!b.path("ownerKey").isTextual()||!b.path("ownerKey").asText().matches("[A-Za-z0-9_-]{43}"))throw Problem.bad();
        if(action.equals("open")){
            if(!DemoModel.roles().containsKey(b.path("actorKey").asText()))throw Problem.bad();
            if(b.has("expectedContextId")&&!uuid(b.path("expectedContextId").asText()))throw Problem.bad();
            if(b.has("renewalKey")&&(!uuid(b.path("renewalKey").asText())||!b.has("expectedContextId")))throw Problem.bad();
        }else if(!uuid(b.path("contextId").asText()))throw Problem.bad();
    }
    String visitor(Map<String,Object> row){try{Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(demo.secret.getBytes(StandardCharsets.US_ASCII),"HmacSHA256"));return Base64.getUrlEncoder().withoutPadding().encodeToString(m.doFinal(("durable-demo-v1|"+row.get("epoch")+"|"+row.get("owner_hash")+"|"+row.get("context_id")).getBytes(StandardCharsets.US_ASCII)));}catch(Exception e){throw new IllegalStateException();}}
    JsonNode input(Map<String,Object> row,String actor){var n=demo.json.createObjectNode();n.put("visitorKey",visitor(row));n.put("issuedAt",issuedAt(row));if(actor!=null)n.put("actorKey",actor);return n;}
    Map<String,Object> binding(JsonNode b,boolean open){
        String owner=DemoService.sha(b.path("ownerKey").asText());
        try{return demo.tx.execute(st->{
            var control=demo.control();Instant now=demo.now();long minute=now.getEpochSecond()/60;
            var rows=demo.db.queryForList("SELECT * FROM demo_bootstrap WHERE owner_hash=? FOR UPDATE",owner);
            Map<String,Object> row=rows.isEmpty()?null:rows.getFirst();
            if(row!=null){if(!demo.epoch.equals(row.get("epoch")))throw new Problem(409,"demo_context_changed");verify(row);}
            else if(latest.containsKey(owner))throw new Problem(503,"demo_unavailable");
            boolean renew=b.has("renewalKey");String expected=b.path(open?"expectedContextId":"contextId").asText();
            if(!open){if(row==null)throw new Problem(404,"demo_not_found");if(!expected.equals(row.get("context_id")))throw new Problem(409,"demo_context_changed");return row;}
            if(renew&&row!=null&&expected.equals(row.get("previous_context"))&&b.path("renewalKey").asText().equals(row.get("renewal_key")))return row;
            if(row!=null&&b.has("expectedContextId")&&!expected.equals(row.get("context_id")))throw new Problem(409,"demo_context_changed");
            String[] previous=null;
            if(row==null&&!renew&&previousEpoch.containsKey(owner))throw new Problem(409,"demo_context_changed");
            if(row==null&&renew){
                String old=previousEpoch.get(owner);previous=old==null?null:old.split(":",-1);
                if(previous==null||!previous[2].equals(expected)||!Instant.ofEpochMilli(Long.parseLong(previous[3])).isBefore(demo.notBefore))throw new Problem(409,"demo_context_changed");
            }else if(row==null&&b.has("expectedContextId"))throw new Problem(409,"demo_context_changed");
            if(renew&&row!=null){
                var old=demo.space(DemoService.sha(visitor(row)));
                if(old!=null&&!"DELETED".equals(old.get("state")))throw new Problem(409,"demo_cleanup_pending");
                // An unprovisioned binding may be renewed only after its immutable hard deadline.
                if(old==null&&!demo.retiredVisitors.contains(demo.epoch+":"+DemoService.sha(visitor(row)))&&now.isBefore(DemoService.time(row.get("issued_at")).plusSeconds(demo.ttl)))throw new Problem(409,"demo_cleanup_pending");
            }
            if(row==null||renew){
                if(row==null&&demo.db.queryForObject("SELECT COUNT(*) FROM demo_bootstrap",Long.class)>=50000)throw new Problem(503,"demo_capacity");
                demo.rate(control,"demo_control","id=?",1,"provision",demo.provisionRate,minute);
                String previousContext=row==null?(renew?expected:null):row.get("context_id").toString();
                String context=UUID.randomUUID().toString();Timestamp issue=Timestamp.from(Instant.ofEpochMilli(now.toEpochMilli()));
                demo.db.update("INSERT INTO demo_bootstrap(owner_hash,context_id,epoch,issued_at,previous_context,renewal_key) VALUES(?,?,?,?,?,?) ON DUPLICATE KEY UPDATE context_id=VALUES(context_id),epoch=VALUES(epoch),issued_at=VALUES(issued_at),previous_context=VALUES(previous_context),renewal_key=VALUES(renewal_key)",owner,context,demo.epoch,issue,previousContext,renew?b.path("renewalKey").asText():null);
                row=demo.db.queryForMap("SELECT * FROM demo_bootstrap WHERE owner_hash=?",owner);append(row);
            }
            return row;
        });}catch(TransactionException e){throw new Problem(503,"outcome_unknown");}
    }
    Map<String,Object> request(JsonNode b,String action){
        enabled();demo.admitControl(null,false);fields(b,action);var row=binding(b,action.equals("open"));
        JsonNode input=input(row,action.equals("open")?b.path("actorKey").asText():null);
        Map<String,Object> descriptor=action.equals("open")?demo.resolve(input):demo.status(input,action.equals("close"));
        var result=new LinkedHashMap<String,Object>();result.put("contextId",row.get("context_id"));result.put("issuedAt",issuedAt(row));result.put("space",descriptor);return result;
    }
    Map<String,Object> recover(JsonNode b){
        enabled();demo.admitControl(null,false);if(b==null||!b.isObject()||b.size()!=1||!b.path("ownerKey").isTextual()||!b.path("ownerKey").asText().matches("[A-Za-z0-9_-]{43}"))throw Problem.bad();
        return demo.tx.execute(st->{demo.control();
            var rows=demo.db.queryForList("SELECT * FROM demo_bootstrap WHERE owner_hash=? FOR UPDATE",DemoService.sha(b.path("ownerKey").asText()));
            if(rows.isEmpty()){
                String owner=DemoService.sha(b.path("ownerKey").asText());
                if(latest.containsKey(owner))throw new Problem(503,"demo_unavailable");
                String old=previousEpoch.get(owner);
                if(old!=null){String[] p=old.split(":",-1);Instant issue=Instant.ofEpochMilli(Long.parseLong(p[3]));if(issue.isBefore(demo.notBefore))return Map.of("contextId",p[2],"issuedAt",issuedAt(Map.of("issued_at",Timestamp.from(issue))));}
                throw new Problem(404,"demo_not_found");
            }var row=rows.getFirst();
            if(!demo.epoch.equals(row.get("epoch")))throw new Problem(409,"demo_context_changed");verify(row);
            return Map.of("contextId",row.get("context_id"),"issuedAt",issuedAt(row));
        });
    }
    void authorize(HttpServletRequest request){
        if(!RuntimeConfig.production())return;
        demo.gateway(request.getHeader("X-Demo-Gateway"));
        demo.admitControl(null,false);
        var body=demo.json.createObjectNode();body.put("ownerKey",Objects.toString(request.getHeader("X-Demo-Owner"),""));body.put("contextId",Objects.toString(request.getHeader("X-Demo-Context"),""));
        fields(body,"status");var row=binding(body,false);
        String auth=request.getHeader("Authorization");if(auth==null||!auth.startsWith("Bearer "))throw new Problem(401,"unauthorized");
        Long count=demo.db.queryForObject("SELECT COUNT(*) FROM demo_space p JOIN demo_actor a ON a.space_id=p.id JOIN app_session s ON s.user_id=a.user_id WHERE p.visitor_hash=? AND s.token_hash=?",Long.class,DemoService.sha(visitor(row)),DemoService.sha(auth.substring(7)));
        if(count==null||count!=1)throw new Problem(404,"not_found");
    }
    @PreDestroy void stop()throws Exception{if(journal!=null)journal.close();}
}

@RestController final class DemoBootstrapController {
    final DemoBootstrap bootstrap;
    DemoBootstrapController(DemoBootstrap bootstrap){this.bootstrap=bootstrap;}
    @PostMapping("/api/v1/demo/bootstrap") Object open(HttpServletRequest r,@RequestBody JsonNode body){bootstrap.demo.gateway(r.getHeader("Authorization"));return bootstrap.request(body,"open");}
    @PostMapping("/api/v1/demo/bootstrap/status") Object status(HttpServletRequest r,@RequestBody JsonNode body){bootstrap.demo.gateway(r.getHeader("Authorization"));return bootstrap.request(body,"status");}
    @PostMapping("/api/v1/demo/bootstrap/close") Object close(HttpServletRequest r,@RequestBody JsonNode body){bootstrap.demo.gateway(r.getHeader("Authorization"));return bootstrap.request(body,"close");}
    @PostMapping("/api/v1/demo/bootstrap/binding") Object recover(HttpServletRequest r,@RequestBody JsonNode body){bootstrap.demo.gateway(r.getHeader("Authorization"));return bootstrap.recover(body);}
}
