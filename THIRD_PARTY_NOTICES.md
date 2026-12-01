# Third-party components

This repository distributes application source rather than dependency JAR binaries. Maven resolves the pinned dependency versions. The accompanying dependency lock records the actual reviewed runtime library names and SHA-256 digests; it is not a package-manager enforcement mechanism.

- Spring Boot / Spring Framework / Spring JDBC: Apache License 2.0. https://spring.io/projects/spring-boot
- HikariCP: Apache License 2.0. https://github.com/brettwooldridge/HikariCP
- Apache Tomcat: Apache License 2.0. https://tomcat.apache.org/
- Jackson: Apache License 2.0. https://github.com/FasterXML/jackson
- Flyway community components: retain the exact upstream license for the selected version; Maven resolves them separately. https://github.com/flyway/flyway
- MySQL Connector/J: GPLv2 with Universal FOSS Exception, upstream terms apply. No Connector/J binary is bundled in this source repository. https://dev.mysql.com/doc/connector-j/en/connector-j-licensing.html

Do not infer that a dependency license licenses the original application source.
