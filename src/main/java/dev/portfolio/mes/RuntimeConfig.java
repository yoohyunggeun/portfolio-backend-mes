package dev.portfolio.mes;

import com.zaxxer.hikari.HikariConfig;
import org.springframework.boot.SpringApplication;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/** Explicit disposable-container configuration; legacy loopback configuration is unchanged. */
final class RuntimeConfig {
    private static final String APP="mes", PREFIX="MES", SCHEMA="mes_sandbox";
    private static final Map<String,String> VALUES=new HashMap<>();
    private static boolean prepared;
    static boolean container(){
        String mode=System.getenv("DEMO_RUN_MODE");
        if(mode==null)return false;
        if(!mode.equals("container-validation-v1"))throw fail();
        return true;
    }
    static synchronized void prepare(){
        if(!container()||prepared)return;
        for(String key:System.getProperties().stringPropertyNames()){if(key.startsWith("spring.")||key.startsWith("server.")||key.startsWith("javax.net.ssl."))throw fail();}
        for(String key:System.getenv().keySet()){
            if(key.startsWith("SPRING_")||key.startsWith("SERVER_")||Set.of("JAVA_TOOL_OPTIONS","_JAVA_OPTIONS","JDK_JAVA_OPTIONS").contains(key))throw fail();
        }
        for(String key:List.of(PREFIX+"_DB_URL",PREFIX+"_DB_USER",PREFIX+"_DB_PASSWORD",PREFIX+"_HTTP_PORT",PREFIX+"_SANDBOX","DEMO_DB_USER","DEMO_DB_PASSWORD","DEMO_GATEWAY_TOKEN","DEMO_EPOCH","DEMO_NOT_BEFORE","DEMO_PRIVATE_DIR","DB_ROOT_PASSWORD","DEMO_TRUSTSTORE_PASSWORD")){
            if(System.getenv(key)!=null)throw fail();
        }
        Map<String,String> next=new HashMap<>();
        next.put(PREFIX+"_SANDBOX","isolated-synthetic");
        next.put(PREFIX+"_HTTP_PORT","8080");
        next.put(PREFIX+"_DB_URL","jdbc:mysql://demo-mysql:3306/"+SCHEMA+"?sslMode=VERIFY_IDENTITY&allowPublicKeyRetrieval=false&connectionTimeZone=UTC");
        next.put(PREFIX+"_DB_USER","mes_runtime");
        next.put(PREFIX+"_DB_PASSWORD",secret(PREFIX+"_DB_PASSWORD_FILE","/run/secrets/"+APP+"-runtime-password"));
        next.put("DEMO_DB_USER","mes_demo");
        next.put("DEMO_DB_PASSWORD",secret("DEMO_DB_PASSWORD_FILE","/run/secrets/"+APP+"-maintenance-password"));
        next.put("DEMO_GATEWAY_TOKEN",secret("DEMO_GATEWAY_TOKEN_FILE","/run/secrets/"+APP+"-gateway-token"));
        next.put("TLS_PASSWORD",secret("DEMO_TRUSTSTORE_PASSWORD_FILE","/run/secrets/demo-truststore-password"));
        String fixture=readFixed(Path.of("/run/config/fixture-id"),128);
        if(!UUID.fromString(fixture).toString().equals(fixture))throw fail();
        next.put("FIXTURE_ID",fixture);
        String epoch=readFixed(Path.of("/run/config/"+APP+"-epoch"),128);
        if(!UUID.fromString(epoch).toString().equals(epoch))throw fail();
        next.put("DEMO_EPOCH",epoch);
        String floor=readFixed(Path.of("/run/config/"+APP+"-not-before"),128);
        if(!Instant.parse(floor).toString().equals(floor))throw fail();
        next.put("DEMO_NOT_BEFORE",floor);
        regular(Path.of("/run/tls/demo-trust.p12"),1024*1024);
        next.put("DEMO_PRIVATE_DIR","/var/lib/demo-retirement");
        VALUES.putAll(next);prepared=true;
    }
    static String value(String key){prepare();return VALUES.containsKey(key)?VALUES.get(key):System.getenv(key);}
    static void checkContainer(){prepare();}
    static String secret(String variable,String exact){
        String path=System.getenv(variable);
        if(path==null||!path.equals(exact))throw fail();
        String value=readFixed(Path.of(exact),1024);
        if(!value.matches("[A-Za-z0-9_-]{43}"))throw fail();
        return value;
    }
    static Path regular(Path path,int maximum){
        try{
            Path absolute=path.toAbsolutePath().normalize();
            if(!absolute.equals(path))throw fail();
            for(Path p=absolute;p!=null;p=p.getParent())if(Files.isSymbolicLink(p))throw fail();
            if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.size(path)>maximum)throw fail();
            return path;
        }catch(Exception e){throw fail();}
    }
    static String readFixed(Path path,int maximum){
        try{
            regular(path,maximum);
            byte[] bytes=Files.readAllBytes(path);
            if(bytes.length>maximum)throw fail();
            String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            if(text.endsWith("\r\n"))text=text.substring(0,text.length()-2);
            else if(text.endsWith("\n"))text=text.substring(0,text.length()-1);
            if(text.isEmpty()||text.indexOf('\n')>=0||text.indexOf('\r')>=0||text.indexOf('\0')>=0)throw fail();
            return text;
        }catch(Exception e){throw fail();}
    }
    static Properties tlsProperties(){
        Properties p=new Properties();
        if(container()){
            prepare();
            p.setProperty("trustCertificateKeyStoreUrl","file:/run/tls/demo-trust.p12");
            p.setProperty("trustCertificateKeyStoreType","PKCS12");
            p.setProperty("trustCertificateKeyStorePassword",VALUES.get("TLS_PASSWORD"));
            p.setProperty("fallbackToSystemTrustStore","false");
            p.setProperty("connectTimeout","1500");p.setProperty("socketTimeout","5000");
        }
        return p;
    }
    static void tls(HikariConfig config){if(container())config.setDataSourceProperties(tlsProperties());}
    static void launch(Class<?> application,String[] args){
        if(container()&&args.length!=0)throw fail();
        SpringApplication boot=new SpringApplication(application);
        if(container()){
            prepare();if(System.getenv("DB_ROOT_PASSWORD_FILE")!=null)throw fail();Map<String,Object> props=new HashMap<>(VALUES);
            props.remove("TLS_PASSWORD");props.remove("FIXTURE_ID");
            props.put("server.address","0.0.0.0");props.put("server.port",8080);
            props.put("spring.datasource.url",VALUES.get(PREFIX+"_DB_URL"));props.put("spring.datasource.username",VALUES.get(PREFIX+"_DB_USER"));props.put("spring.datasource.password",VALUES.get(PREFIX+"_DB_PASSWORD"));props.put("spring.flyway.enabled",false);
            props.put("spring.lifecycle.timeout-per-shutdown-phase","20s");
            tlsProperties().forEach((k,v)->props.put("spring.datasource.hikari.data-source-properties."+k,v));
            boot.addInitializers(context->context.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("disposable-container-fixed",props)));
        }
        boot.run(args);
    }
    static IllegalStateException fail(){return new IllegalStateException("container_configuration_rejected");}
}
