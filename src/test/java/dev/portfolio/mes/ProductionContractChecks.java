package dev.portfolio.mes;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
public final class ProductionContractChecks {
    public static void main(String[] args){
        if(System.getenv("DEMO_RUN_MODE")!=null)throw new AssertionError("isolated unit process only");
        if(RuntimeConfig.production()||RuntimeConfig.container())throw new AssertionError("native default changed");
        if(!DemoBootstrap.issuedAt(Map.of("issued_at",Timestamp.from(Instant.parse("2026-12-01T00:00:00Z")))).equals("2026-12-01T00:00:00.000Z"))throw new AssertionError("whole second");
        if(!DemoBootstrap.issuedAt(Map.of("issued_at",Timestamp.from(Instant.parse("2026-12-01T00:00:00.123Z")))).equals("2026-12-01T00:00:00.123Z"))throw new AssertionError("millisecond");
        if(!DemoBootstrap.issuedAt(Map.of("issued_at",Timestamp.from(Instant.parse("2026-12-01T00:00:00.123999Z")))).equals("2026-12-01T00:00:00.123Z"))throw new AssertionError("microsecond format truncation");
        if(DemoBootstrap.uuid("1-1-1-1-1")||DemoBootstrap.uuid("AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA"))throw new AssertionError("UUID canonical validation");
        if(SchemaReadiness.expectedCount(false)!=2||SchemaReadiness.expectedCount(true)!=3)throw new AssertionError("explicit native/container history");
        if(!SchemaReadiness.countsMatch(3,3,3)||SchemaReadiness.countsMatch(3,2,3)||SchemaReadiness.countsMatch(3,3,4))throw new AssertionError("failed or extra migration accepted");
        System.out.println("PRODUCTION_CONTRACT_CHECKS 7 PASS; no DB/network/runtime");
    }
}
