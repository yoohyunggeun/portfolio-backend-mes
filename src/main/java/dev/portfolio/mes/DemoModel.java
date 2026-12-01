package dev.portfolio.mes;
import java.time.*;import java.sql.Timestamp;import java.util.*;
/** Fixed organization adapter. Entire visitor cleanup differs from business purge. */
final class DemoModel{
 static boolean task(){return false;}
 static String dbUrl(){return Guard.env("MES_DB_URL");}
 static Map<String,String> roles(){return Map.of("managerA","MANAGER","operatorA","OPERATOR","viewerA","VIEWER");}
 static String display(String key){return key.equals("managerA")?"생산 관리자":key.equals("operatorA")?"생산 담당":"조회 담당";}
 static void seed(DemoService d,String space,String scope,Instant end){
  d.db.update("INSERT INTO organization(id,name) VALUES(?,?)",scope,"나의 생산 체험");
  for(var r:new TreeMap<>(roles()).entrySet()){String id=UUID.randomUUID().toString();d.db.update("INSERT INTO app_user(id,display_name) VALUES(?,?)",id,display(r.getKey()));d.db.update("INSERT INTO membership VALUES(?,?,?)",scope,id,r.getValue());d.db.update("INSERT INTO demo_actor(space_id,actor_key,user_id,role,display_name) VALUES(?,?,?,?,?)",space,r.getKey(),id,r.getValue(),display(r.getKey()));d.db.update("INSERT INTO app_session(token_hash,organization_id,user_id,expires_at,revoked_at) VALUES(?,?,?,?,NULL)",DemoService.sha(d.token(space,r.getKey())),scope,id,Timestamp.from(end));}
  String actor=d.db.queryForObject("SELECT user_id FROM demo_actor WHERE space_id=? AND actor_key='managerA'",String.class,space);
  for(String kind:List.of("MATERIAL","FINISHED")){String item=UUID.randomUUID().toString();identity(d,item,scope,actor,"ITEM");d.db.update("INSERT INTO item(id,organization_id,code,name,kind,created_at,updated_at) VALUES(?,?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",item,scope,kind.equals("MATERIAL")?"PACK-PAPER":"PACK-SET",kind.equals("MATERIAL")?"포장 원지":"완성 포장 세트",kind);d.db.update("INSERT INTO inventory(organization_id,item_id,kind) VALUES(?,?,?)",scope,item,kind);}
 }
 static void identity(DemoService d,String id,String scope,String actor,String type){d.db.update("INSERT INTO resource_identity(id,organization_id,type,actor_id,created_at) VALUES(?,?,?,?,UTC_TIMESTAMP(6))",id,scope,type,actor);}
 static void clean(DemoService d,String space,String scope){
  if(d.db.queryForObject("SELECT COUNT(*) FROM demo_space WHERE id=? AND scope_id=? AND state='DRAINING'",Long.class,space,scope)!=1)throw new IllegalStateException("demo_cleanup_scope");
  var actors=d.db.queryForList("SELECT user_id FROM demo_actor WHERE space_id=?",space);
  for(var a:actors)if(d.db.queryForObject("SELECT COUNT(*) FROM membership WHERE user_id=? AND organization_id<>?",Long.class,a.get("user_id"),scope)!=0)throw new IllegalStateException("demo_cross_scope_actor");
  for(String table:List.of("idempotency_record","deletion_receipt","production_result","stock_journal","resource_event","material_line","production_order","inventory","item","resource_identity"))d.db.update("DELETE FROM "+table+" WHERE organization_id=?",scope);
  d.db.update("DELETE FROM demo_request WHERE space_id=?",space);d.db.update("DELETE FROM demo_lease WHERE space_id=?",space);
  d.db.update("DELETE FROM app_session WHERE organization_id=?",scope);d.db.update("DELETE FROM membership WHERE organization_id=?",scope);d.db.update("DELETE FROM organization WHERE id=?",scope);d.db.update("DELETE FROM demo_actor WHERE space_id=?",space);
  for(var a:actors)d.db.update("DELETE FROM app_user WHERE id=?",a.get("user_id"));
 }
}
