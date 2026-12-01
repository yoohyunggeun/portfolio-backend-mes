package dev.portfolio.mes;

import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;

/** Offline application-demo epoch transition. Never invoked by an HTTP endpoint. */
final class ProductionEpochTransition {
    static void run()throws Exception {
        if(!RuntimeConfig.production())throw RuntimeConfig.fail();RuntimeConfig.prepare();
        String url=RuntimeConfig.value("MES_DB_URL");
        DriverManagerDataSource source=new DriverManagerDataSource();source.setUrl(url);source.setConnectionProperties(ProductionMigration.credentials(RuntimeConfig.value("MES_DB_USER"),RuntimeConfig.value("MES_DB_PASSWORD")));
        try(Connection c=source.getConnection()){
            ProductionMigration.tls(c);ProductionMigration.marker(c,Set.of("READY","MIGRATED"));ProductionMigration.files();
        }
        DemoService demo=new DemoService(new JdbcTemplate(source),new DataSourceTransactionManager(source),new ObjectMapper());
        try{
            demo.timer.shutdownNow();if(!demo.timer.awaitTermination(5,TimeUnit.SECONDS))throw RuntimeConfig.fail();
            // DemoService holds the same exclusive journal lock as a running API. A busy API blocks this job.
            if(demo.notBefore.equals(Instant.EPOCH)||demo.notBefore.isAfter(demo.now()))throw RuntimeConfig.fail();
            if(demo.db.queryForObject("SELECT COUNT(*) FROM demo_bootstrap WHERE epoch=?",Long.class,demo.epoch)!=0||demo.db.queryForObject("SELECT COUNT(*) FROM demo_space WHERE epoch=?",Long.class,demo.epoch)!=0||demo.retired.stream().anyMatch(k->k.startsWith(demo.epoch+":")))throw RuntimeConfig.fail();
            var dates=demo.db.queryForList("SELECT issued_at FROM demo_bootstrap UNION ALL SELECT issued_at FROM demo_space");
            for(var row:dates)if(!DemoService.time(row.get("issued_at")).isBefore(demo.notBefore))throw RuntimeConfig.fail();
            demo.db.update("UPDATE demo_instance_guard SET state='MIGRATED' WHERE id=1");
            long cleaned=0;
            while(true){
                Boolean changed=demo.tx.execute(st->{demo.control();var rows=demo.db.queryForList("SELECT * FROM demo_space WHERE epoch<>? AND state<>'DELETED' ORDER BY created_at,id LIMIT 1 FOR UPDATE",demo.epoch);if(rows.isEmpty())return false;var row=rows.getFirst();demo.drain(row);DemoModel.clean(demo,row.get("id").toString(),row.get("scope_id").toString());demo.db.update("UPDATE demo_space SET state='DELETED',deleted_at=UTC_TIMESTAMP(6) WHERE id=?",row.get("id"));return true;});
                if(!Boolean.TRUE.equals(changed))break;cleaned++;
            }
            Integer removed=demo.tx.execute(st->{demo.control();if(demo.db.queryForObject("SELECT COUNT(*) FROM demo_space WHERE epoch<>? AND state<>'DELETED'",Long.class,demo.epoch)!=0)throw RuntimeConfig.fail();return demo.db.update("DELETE FROM demo_bootstrap WHERE epoch<>? AND issued_at<?",demo.epoch,Timestamp.from(demo.notBefore));});
            System.out.println("PRODUCTION_EPOCH_STAGED oldSpacesCleaned="+cleaned+" oldBindingsRemoved="+removed);
            // The deployment owner must verify old-generation rejection and grants, then explicitly finalize READY.
        }finally{demo.stop();}
    }
}
