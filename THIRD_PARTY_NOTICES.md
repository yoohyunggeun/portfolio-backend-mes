# Third-party components

This repository distributes application source, not dependency JAR binaries. Maven resolves the versions selected by the parent and explicit overrides. `dependencies.lock.json` records the current built library names and artifact digests; it is not a package-manager enforcement mechanism or vulnerability clearance. Original application rights are defined separately in LICENSE.

The following declarations are from the actual packaged artifacts and their Maven POMs, including inherited license declarations. Retain upstream copyright, license and NOTICE material when distributing those components. Upstream source locations are identified by the Maven coordinates; source artifacts are available from Maven Central. No third-party code is relicensed by this repository.

| Maven component | Declared license |
| --- | --- |
| `com.zaxxer:HikariCP:7.0.2` | The Apache Software License, Version 2.0 |
| `commons-logging:commons-logging:1.3.6` | Apache-2.0 |
| `org.flywaydb:flyway-core:12.4.0` | Apache License, Version 2.0 |
| `org.flywaydb:flyway-mysql:12.4.0` | Apache License, Version 2.0 |
| `com.fasterxml.jackson.core:jackson-annotations:2.21` | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.core:jackson-core:2.21.8` | The Apache Software License, Version 2.0 |
| `tools.jackson.core:jackson-core:3.1.8` | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.core:jackson-databind:2.21.8` | The Apache Software License, Version 2.0 |
| `tools.jackson.core:jackson-databind:3.1.8` | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.datatype:jackson-datatype-jdk8:2.21.8` | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.21.8` | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.module:jackson-module-parameter-names:2.21.8` | The Apache Software License, Version 2.0 |
| `jakarta.annotation:jakarta.annotation-api:3.0.0` | EPL 2.0 / GPL2 w/ CPE |
| `org.jspecify:jspecify:1.0.1` | The Apache License, Version 2.0 |
| `org.slf4j:jul-to-slf4j:2.0.20` | MIT |
| `org.apache.logging.log4j:log4j-api:2.25.5` | Apache-2.0 |
| `org.apache.logging.log4j:log4j-to-slf4j:2.25.5` | Apache-2.0 |
| `ch.qos.logback:logback-classic:1.5.38` | EPL-2.0 / LGPL-2.1-only |
| `ch.qos.logback:logback-core:1.5.38` | EPL-2.0 / LGPL-2.1-only |
| `io.micrometer:micrometer-commons:1.17.3` | The Apache Software License, Version 2.0 |
| `io.micrometer:micrometer-observation:1.17.3` | The Apache Software License, Version 2.0 |
| `com.mysql:mysql-connector-j:26.10.0` | The GNU General Public License, v2 with Universal FOSS Exception, v1.0 |
| `org.slf4j:slf4j-api:2.0.20` | MIT |
| `org.yaml:snakeyaml:2.6` | Apache License, Version 2.0 |
| `org.springframework:spring-aop:7.0.11` | Apache License, Version 2.0 |
| `org.springframework:spring-beans:7.0.11` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot:4.1.3` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot-autoconfigure:4.1.3` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot-flyway:4.1.3` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot-http-converter:4.1.3` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot-jackson2:4.1.3` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot-jarmode-tools:4.1.3` | Apache License 2.0 |
| `org.springframework.boot:spring-boot-jdbc:4.1.3` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot-persistence:4.1.3` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot-servlet:4.1.3` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot-sql:4.1.3` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot-tomcat:4.1.3` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot-transaction:4.1.3` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot-web-server:4.1.3` | Apache License, Version 2.0 |
| `org.springframework.boot:spring-boot-webmvc:4.1.3` | Apache License, Version 2.0 |
| `org.springframework:spring-context:7.0.11` | Apache License, Version 2.0 |
| `org.springframework:spring-core:7.0.11` | Apache License, Version 2.0 |
| `org.springframework:spring-expression:7.0.11` | Apache License, Version 2.0 |
| `org.springframework:spring-jdbc:7.0.11` | Apache License, Version 2.0 |
| `org.springframework:spring-tx:7.0.11` | Apache License, Version 2.0 |
| `org.springframework:spring-web:7.0.11` | Apache License, Version 2.0 |
| `org.springframework:spring-webmvc:7.0.11` | Apache License, Version 2.0 |
| `org.apache.tomcat.embed:tomcat-embed-core:11.0.29` | Apache License, Version 2.0 |
| `org.apache.tomcat.embed:tomcat-embed-el:11.0.29` | Apache License, Version 2.0 |
| `org.apache.tomcat.embed:tomcat-embed-websocket:11.0.29` | Apache License, Version 2.0 |

Logback offers EPL 2.0 or LGPL 2.1 at the licensee's choice: https://logback.qos.ch/license.html . MySQL Connector/J retains its GPLv2 and Universal FOSS Exception terms; no Connector/J binary is included in this source repository: https://oss.oracle.com/licenses/universal-foss-exception/ . These terms do not relicense the original application source. Public image or binary redistribution is a separate packaging action and must preserve the applicable component notices and source-availability obligations.
