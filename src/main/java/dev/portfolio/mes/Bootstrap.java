package dev.portfolio.mes;
import java.sql.*;import java.security.SecureRandom;import java.nio.file.*;import java.util.*;import java.time.*;import com.fasterxml.jackson.databind.ObjectMapper;import org.flywaydb.core.Flyway;
final class Bootstrap{
 static String secret(){byte[] b=new byte[32];new SecureRandom().nextBytes(b);return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
 static void run()throws Exception{
  String url=Guard.env("MES_DB_URL"),password=Guard.env("MES_DB_PASSWORD"),rootPassword=Guard.env("MES_ROOT_PASSWORD");Path descriptor=Path.of(Guard.env("MES_DESCRIPTOR"));if(Files.exists(descriptor)||!password.matches("[A-Za-z0-9_-]{43}")||!rootPassword.matches("[A-Za-z0-9_-]{43}"))throw new IllegalStateException("fresh_fixture_required");
  try(Connection c=DriverManager.getConnection(url.replace("/mes_sandbox?","/?"),"root","");Statement st=c.createStatement()){
   try(ResultSet r=st.executeQuery("SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='mes_sandbox'")){r.next();if(r.getInt(1)!=0)throw new IllegalStateException("existing_schema_rejected");}st.execute("CREATE DATABASE mes_sandbox CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_cs");
  }
  Flyway.configure().dataSource(url,"root","").locations("classpath:db/migration").target("002").load().migrate();
  String orgA=UUID.randomUUID().toString(),orgB=UUID.randomUUID().toString();Map<String,String> users=new LinkedHashMap<>(),sessions=new LinkedHashMap<>();
  try(Connection c=DriverManager.getConnection(url,"root","");Statement st=c.createStatement()){
   try(PreparedStatement p=c.prepareStatement("INSERT INTO organization VALUES(?,?),(?,?)")){p.setString(1,orgA);p.setString(2,"한빛 제조");p.setString(3,orgB);p.setString(4,"서해 공방");p.executeUpdate();}
   for(String k:List.of("managerA","operatorA","viewerA","managerB")){
    String id=UUID.randomUUID().toString();users.put(k,id);try(PreparedStatement p=c.prepareStatement("INSERT INTO app_user VALUES(?,?)")){p.setString(1,id);p.setString(2,switch(k){case"managerA"->"김민서";case"operatorA"->"이도윤";case"viewerA"->"박서연";default->"정지훈";});p.executeUpdate();}
    try(PreparedStatement p=c.prepareStatement("INSERT INTO membership VALUES(?,?,?)")){p.setString(1,k.equals("managerB")?orgB:orgA);p.setString(2,id);p.setString(3,k.startsWith("manager")?"MANAGER":k.startsWith("operator")?"OPERATOR":"VIEWER");p.executeUpdate();}
   }
   for(String k:List.of("managerA","operatorA","viewerA","managerB","expired","revoked")){String token=secret();sessions.put(k,token);try(PreparedStatement p=c.prepareStatement("INSERT INTO app_session VALUES(?,?,?,?,?)")){p.setString(1,MesService.sha(token));p.setString(2,k.equals("managerB")?orgB:orgA);p.setString(3,users.getOrDefault(k,users.get("managerA")));p.setTimestamp(4,Timestamp.from(Instant.now().plusSeconds(k.equals("expired")?-60:3600)));p.setTimestamp(5,k.equals("revoked")?Timestamp.from(Instant.now()):null);p.executeUpdate();}}
   st.execute("CREATE USER 'mes_runtime'@'localhost' IDENTIFIED BY '"+password+"'");
   for(String t:List.of("organization","app_user","membership","app_session","resource_identity","item","inventory","production_order","material_line","resource_event","stock_journal","production_result","deletion_receipt","idempotency_record","flyway_schema_history"))st.execute("GRANT SELECT ON mes_sandbox."+t+" TO 'mes_runtime'@'localhost'");
   st.execute("GRANT UPDATE(token_hash) ON mes_sandbox.app_session TO 'mes_runtime'@'localhost'");st.execute("GRANT UPDATE(role) ON mes_sandbox.membership TO 'mes_runtime'@'localhost'");
   for(String t:List.of("item","inventory","production_order"))st.execute("GRANT INSERT,UPDATE,DELETE ON mes_sandbox."+t+" TO 'mes_runtime'@'localhost'");
   for(String t:List.of("material_line","resource_event"))st.execute("GRANT INSERT,DELETE ON mes_sandbox."+t+" TO 'mes_runtime'@'localhost'");
   for(String t:List.of("resource_identity","stock_journal","production_result","deletion_receipt","idempotency_record"))st.execute("GRANT INSERT ON mes_sandbox."+t+" TO 'mes_runtime'@'localhost'");
   st.execute("GRANT UPDATE(deleted_at) ON mes_sandbox.resource_identity TO 'mes_runtime'@'localhost'");
   st.execute("GRANT UPDATE(response_json,response_status,etag) ON mes_sandbox.idempotency_record TO 'mes_runtime'@'localhost'");
   st.execute("ALTER USER 'root'@'localhost' IDENTIFIED BY '"+rootPassword+"'");
  }
  Map<String,Object> f=new LinkedHashMap<>();f.put("syntheticOnly",true);f.put("apiUrl","http://127.0.0.1:3430");f.put("organizationA",orgA);f.put("organizationB",orgB);f.put("users",users);f.put("sessions",sessions);f.put("sessionExpiresAt",Instant.now().plusSeconds(3600).toString());f.put("dbUrl",url);f.put("dbRootPassword",rootPassword);f.put("dbRuntimePassword",password);new ObjectMapper().writeValue(descriptor.toFile(),f);
 }
}
