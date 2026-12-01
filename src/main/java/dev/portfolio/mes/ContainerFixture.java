package dev.portfolio.mes;

import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** One-shot initializer for a fresh disposable schema, never an existing local or production schema. */
final class ContainerFixture {
    private static final String PREFIX="MES", SCHEMA="mes_sandbox";
    static Properties credentials(String user,String password){
        Properties p=RuntimeConfig.tlsProperties();p.setProperty("user",user);p.setProperty("password",password);return p;
    }
    static void verify()throws Exception {
        if(RuntimeConfig.production()){ProductionMigration.verify();return;}
        try(Connection c=DriverManager.getConnection(RuntimeConfig.value(PREFIX+"_DB_URL"),credentials(RuntimeConfig.value(PREFIX+"_DB_USER"),RuntimeConfig.value(PREFIX+"_DB_PASSWORD")))){verify(c);}
    }
    static void verify(Connection c)throws Exception {
        try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SHOW SESSION STATUS LIKE 'Ssl_cipher'")){if(!r.next()||r.getString(2).isEmpty())throw RuntimeConfig.fail();}
        try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT fixture_id,mode,state FROM demo_instance_guard WHERE id=1")){
            if(!r.next()||!RuntimeConfig.value("FIXTURE_ID").equals(r.getString(1))||!"container-validation-v1".equals(r.getString(2))||!"READY".equals(r.getString(3))||r.next())throw RuntimeConfig.fail();
        }
        Path journal=Path.of("/var/lib/demo-retirement/demo-retired.private.journal");
        RuntimeConfig.regular(journal,5*1024*1024);
    }
    static void initialize()throws Exception {
        if(RuntimeConfig.production())throw RuntimeConfig.fail();
        RuntimeConfig.prepare();
        String root=RuntimeConfig.secret("DB_ROOT_PASSWORD_FILE","/run/secrets/demo-root-password");
        String url=RuntimeConfig.value(PREFIX+"_DB_URL");
        String server=url.replace("/"+SCHEMA+"?","/?");
        try(Connection c=DriverManager.getConnection(server,credentials("root",root));Statement s=c.createStatement()){
            try(ResultSet r=s.executeQuery("SELECT GET_LOCK('container-init-"+SCHEMA+"',0)")){if(!r.next()||r.getInt(1)!=1)throw RuntimeConfig.fail();}
            try {
                boolean exists;
                try(ResultSet r=s.executeQuery("SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='"+SCHEMA+"'")){r.next();exists=r.getInt(1)!=0;}
                if(exists){s.execute("USE "+SCHEMA);verify(c);System.out.println("CONTAINER_FIXTURE_VALIDATED");return;}
                Path dir=Path.of("/var/lib/demo-retirement");
                if(Files.isSymbolicLink(dir)||!Files.isDirectory(dir))throw RuntimeConfig.fail();
                try(var paths=Files.list(dir)){if(paths.anyMatch(p->!p.getFileName().toString().equals(".container-volume-template")))throw RuntimeConfig.fail();}
                s.execute("CREATE DATABASE "+SCHEMA+" CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_cs");
                s.execute("USE "+SCHEMA);
                DriverManagerDataSource source=new DriverManagerDataSource();source.setUrl(url);source.setConnectionProperties(credentials("root",root));
                Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
                s.execute("CREATE TABLE demo_instance_guard(id TINYINT PRIMARY KEY CHECK(id=1),fixture_id CHAR(36) NOT NULL,mode VARCHAR(40) NOT NULL,state VARCHAR(16) NOT NULL)");
                try(PreparedStatement p=c.prepareStatement("INSERT INTO demo_instance_guard VALUES(1,?,'container-validation-v1','BUILDING')")){p.setString(1,RuntimeConfig.value("FIXTURE_ID"));p.executeUpdate();}
                s.execute("CREATE USER 'mes_runtime'@'%' IDENTIFIED BY '"+RuntimeConfig.value(PREFIX+"_DB_PASSWORD")+"' REQUIRE SSL");
                s.execute("CREATE USER 'mes_demo'@'%' IDENTIFIED BY '"+RuntimeConfig.value("DEMO_DB_PASSWORD")+"' REQUIRE SSL");
                String grants;
                try(var in=Objects.requireNonNull(ContainerFixture.class.getResourceAsStream("/container/runtime-grants.sql"))){grants=new String(in.readAllBytes(),StandardCharsets.UTF_8);}
                grants=grants.replaceAll("(?m)^--[^\\n]*","");
                for(String sql:grants.split(";")){
                    sql=sql.strip();if(sql.isEmpty())continue;
                    if(!sql.matches("GRANT [A-Z_,()a-z]+ ON "+SCHEMA+"\\.[a-z_]+ TO '(mes_runtime|mes_demo)'@'%'"))throw RuntimeConfig.fail();
                    s.execute(sql);
                }
                for(String user:List.of("mes_runtime","mes_demo"))s.execute("GRANT SELECT ON "+SCHEMA+".demo_instance_guard TO '"+user+"'@'%'");
                Path journal=dir.resolve("demo-retired.private.journal");
                try(FileChannel file=FileChannel.open(journal,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){file.force(true);}
                try(FileChannel directory=FileChannel.open(dir,StandardOpenOption.READ)){directory.force(true);}
                s.execute("UPDATE demo_instance_guard SET state='READY' WHERE id=1");
                verify(c);System.out.println("CONTAINER_FIXTURE_CREATED");
            } finally {s.execute("SELECT RELEASE_LOCK('container-init-"+SCHEMA+"')");}
        }
    }
}
