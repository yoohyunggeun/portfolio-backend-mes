package dev.portfolio.mes;

import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** A reviewed one-shot schema migration identity; never root, never CREATE USER or GRANT. */
final class ProductionMigration {
    static Properties credentials(String user,String password){Properties p=RuntimeConfig.tlsProperties();p.setProperty("user",user);p.setProperty("password",password);return p;}
    static void tls(Connection c)throws Exception{try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SHOW SESSION STATUS LIKE 'Ssl_cipher'")){if(!r.next()||r.getString(2).isEmpty())throw RuntimeConfig.fail();}}
    static Flyway flyway(String user,String password){DriverManagerDataSource source=new DriverManagerDataSource();source.setUrl(RuntimeConfig.value("MES_DB_URL"));source.setConnectionProperties(credentials(user,password));return Flyway.configure().dataSource(source).locations("classpath:db/migration").cleanDisabled(true).load();}
    static void marker(Connection c)throws Exception {
        marker(c,Set.of("READY"));
    }
    static void marker(Connection c,Set<String> states)throws Exception {
        try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT fixture_id,mode,state FROM demo_instance_guard WHERE id=1")){
            if(!r.next()||!RuntimeConfig.value("FIXTURE_ID").equals(r.getString(1))||!System.getenv("DEMO_RUN_MODE").equals(r.getString(2))||!states.contains(r.getString(3))||r.next())throw RuntimeConfig.fail();
        }
    }
    static void files(){for(String name:List.of("demo-retired.private.journal","demo-bootstrap.private.journal"))RuntimeConfig.regular(Path.of("/var/lib/demo-retirement").resolve(name),5*1024*1024);}
    static void verify()throws Exception {
        RuntimeConfig.prepare();String user=RuntimeConfig.value("MES_DB_USER"),password=RuntimeConfig.value("MES_DB_PASSWORD");
        try(Connection c=DriverManager.getConnection(RuntimeConfig.value("MES_DB_URL"),credentials(user,password))){tls(c);marker(c);files();}
        Flyway f=flyway(user,password);f.validate();if(f.info().pending().length!=0)throw RuntimeConfig.fail();
    }
    static void initialize()throws Exception {
        RuntimeConfig.prepareMigration();
        String user="demo_mes_migration",password=RuntimeConfig.secret("DEMO_MIGRATION_PASSWORD_FILE","/run/secrets/mes-migration-password");
        String url=RuntimeConfig.value("MES_DB_URL");
        try(Connection c=DriverManager.getConnection(url,credentials(user,password));Statement s=c.createStatement()){
            FileChannel migrationFence=null;FileLock migrationLock=null;
            tls(c);
            try(ResultSet r=s.executeQuery("SELECT GET_LOCK('production-demo-migrate-mes',0)")){if(!r.next()||r.getInt(1)!=1)throw RuntimeConfig.fail();}
            try{
                boolean exists;try(ResultSet r=s.executeQuery("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='demo_instance_guard'")){r.next();exists=r.getInt(1)!=0;}
                if(exists){
                    marker(c,Set.of("READY","MIGRATED"));files();
                    migrationFence=FileChannel.open(Path.of("/var/lib/demo-retirement/demo-retired.private.journal"),StandardOpenOption.READ,StandardOpenOption.WRITE);
                    migrationLock=migrationFence.tryLock();if(migrationLock==null)throw RuntimeConfig.fail();
                    s.execute("UPDATE demo_instance_guard SET state='MIGRATED' WHERE id=1");
                }
                else {
                    try(ResultSet r=s.executeQuery("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()")){r.next();if(r.getInt(1)!=0)throw RuntimeConfig.fail();}
                    Path dir=Path.of("/var/lib/demo-retirement");if(Files.isSymbolicLink(dir)||!Files.isDirectory(dir))throw RuntimeConfig.fail();
                    try(var entries=Files.list(dir)){if(entries.anyMatch(p->!p.getFileName().toString().equals(".container-volume-template")))throw RuntimeConfig.fail();}
                }
                Flyway f=flyway(user,password);f.migrate();f.validate();
                if(!exists){
                    s.execute("CREATE TABLE demo_instance_guard(id TINYINT PRIMARY KEY CHECK(id=1),fixture_id CHAR(36) NOT NULL,mode VARCHAR(40) NOT NULL,state VARCHAR(16) NOT NULL)");
                    try(PreparedStatement p=c.prepareStatement("INSERT INTO demo_instance_guard VALUES(1,?,?,'BUILDING')")){p.setString(1,RuntimeConfig.value("FIXTURE_ID"));p.setString(2,System.getenv("DEMO_RUN_MODE"));p.executeUpdate();}
                    Path dir=Path.of("/var/lib/demo-retirement");
                    for(String name:List.of("demo-retired.private.journal","demo-bootstrap.private.journal"))try(FileChannel file=FileChannel.open(dir.resolve(name),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){file.force(true);}
                    try(FileChannel directory=FileChannel.open(dir,StandardOpenOption.READ)){directory.force(true);}
                    s.execute("UPDATE demo_instance_guard SET state='MIGRATED' WHERE id=1");
                }
                marker(c,Set.of("MIGRATED"));files();System.out.println("PRODUCTION_DEMO_MIGRATIONS_STAGED");
            }finally{try{s.execute("SELECT RELEASE_LOCK('production-demo-migrate-mes')");}finally{if(migrationLock!=null)migrationLock.release();if(migrationFence!=null)migrationFence.close();}}
        }
    }
}
