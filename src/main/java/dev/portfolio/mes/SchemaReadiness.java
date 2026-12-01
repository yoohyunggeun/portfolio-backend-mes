package dev.portfolio.mes;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
/** Exact known version/success set; native fixture history remains pinned separately. */
final class SchemaReadiness {
    static final int NATIVE_COUNT=2,CONTAINER_COUNT=3;
    static int expectedCount(boolean container){return container?CONTAINER_COUNT:NATIVE_COUNT;}
    static boolean countsMatch(int expected,int knownSuccessful,int allRows){return knownSuccessful==expected&&allRows==expected;}
    static boolean ready(JdbcTemplate db){
        int count=expectedCount(RuntimeConfig.container());var versions=new ArrayList<String>();
        for(int i=1;i<=count;i++)versions.add("'"+String.format(Locale.ROOT,"%03d",i)+"'");
        String sql="SELECT (SELECT COUNT(*) FROM flyway_schema_history WHERE success=1 AND version IN("+String.join(",",versions)+")),(SELECT COUNT(*) FROM flyway_schema_history)";
        return Boolean.TRUE.equals(db.query(sql,r->r.next()&&countsMatch(count,r.getInt(1),r.getInt(2))));
    }
}
