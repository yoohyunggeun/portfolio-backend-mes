package dev.portfolio.mes;
import java.nio.file.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
final class Stage6Fixture {
    static void check()throws Exception {
        if(!"production-rehearsal-v1".equals(System.getenv("DEMO_RUN_MODE")))throw new IllegalStateException("disposable_formal_fixture_only");
        RuntimeConfig.prepare();Guard.check();ProductionMigration.verify();
        if(!RuntimeConfig.value("MES_DB_URL").startsWith("jdbc:mysql://demo-mysql:3306/portfolio_demo_mes?"))throw RuntimeConfig.fail();
    }
    static DriverManagerDataSource runtime()throws Exception{check();DriverManagerDataSource d=new DriverManagerDataSource();d.setUrl(RuntimeConfig.value("MES_DB_URL"));d.setConnectionProperties(ProductionMigration.credentials(RuntimeConfig.value("MES_DB_USER"),RuntimeConfig.value("MES_DB_PASSWORD")));return d;}
    static DriverManagerDataSource admin()throws Exception{check();DriverManagerDataSource d=new DriverManagerDataSource();d.setUrl(RuntimeConfig.value("MES_DB_URL"));d.setConnectionProperties(ProductionMigration.credentials("root",RuntimeConfig.secret("STAGE6_TEST_ROOT_PASSWORD_FILE","/run/secrets/stage6-test-root-password")));return d;}
    static String run()throws Exception{Files.createDirectories(Path.of("evidence"));return Files.createTempDirectory("stage6-owned-").toString();}
    static void resetIndependentWindows(DemoService d){
        d.db.update("UPDATE demo_control SET read_window=0,read_used=0,write_window=0,write_used=0,pdf_window=0,pdf_used=0,provision_window=0,provision_used=0 WHERE id=1");
        d.db.update("UPDATE demo_space SET read_window=0,read_used=0,write_window=0,write_used=0,pdf_window=0,pdf_used=0 WHERE state='ACTIVE'");
        // Total write_attempts, hard deadline and tenant/domain state are preserved. This is not a rate-load test.
    }
}
