# Explicit isolated validation or reviewed production-demo profile. Deployment requires completed release gates.
FROM maven:3.9.12-eclipse-temurin-21@sha256:c3c9d3ac4ce8431a3995c0318b8d390f448e693dd4fabc16e9b68d2e1f3d7b46 AS build
WORKDIR /build
COPY pom.xml ./
COPY src/main ./src/main
COPY docker/Healthcheck.java ./docker/Healthcheck.java
RUN mvn -B -Dmaven.test.skip=true package && mkdir /health && javac -d /health docker/Healthcheck.java

FROM eclipse-temurin:21.0.13.1_2-jre-noble@sha256:5112224de7021c323cbd1ba750c49c4366525aaa91d0b24ce8fe8708f78e4600
RUN groupadd --gid 10001 app && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin app \
 && mkdir -p /opt/app/health /var/lib/demo-retirement \
 && touch /var/lib/demo-retirement/.container-volume-template \
 && chown -R 10001:10001 /var/lib/demo-retirement && chmod 700 /var/lib/demo-retirement
COPY --from=build --chown=10001:10001 /build/target/mes-api-0.1.0.jar /opt/app/application.jar
COPY --from=build --chown=10001:10001 /health/Healthcheck.class /opt/app/health/Healthcheck.class
USER 10001:10001
WORKDIR /opt/app
EXPOSE 8080
STOPSIGNAL SIGTERM
HEALTHCHECK --interval=10s --timeout=4s --start-period=30s --retries=3 CMD ["java","-Xms8m","-Xmx16m","-cp","/opt/app/health","Healthcheck"]
ENTRYPOINT ["java","-Xms32m","-Xmx128m","-XX:MaxMetaspaceSize=128m","-XX:ReservedCodeCacheSize=48m","-XX:MaxDirectMemorySize=24m","-Xss512k","-XX:+ExitOnOutOfMemoryError","-Djava.awt.headless=true","-jar","/opt/app/application.jar"]
