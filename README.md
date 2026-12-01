# Manufacturing execution API

Material/finished masters, production release and consumption, good/defect results, completion and immutable quantity journals.

This is a sanitized **dev** source publication for a portfolio project. It does not contain production deployment configuration, credentials, customer records, private SQL dumps, raw evidence or the original private development history. No main release is published here.

## Current implementation

Java 21, Spring Boot 3.5.16, MySQL 8.4, Flyway 11.15.0 and Connector/J 9.7.0. All database access is scoped by the authenticated organization/project. Mutations use current permissions, optimistic versions and idempotency keys. Archive, restore and permanent deletion have different data-retention semantics.

Visitor workspaces receive independent synthetic actors/data. Admission uses bounded active spaces, write attempts, rate limits, fixed hard/idle expiry and durable leases. Domain writes and whole-space cleanup share the same DB row fence. An external epoch/retirement journal blocks revival of a retired workspace after restoring an older DB. Whole visitor cleanup differs from ordinary record deletion.

Development defaults are per app: four active spaces, 30-minute hard expiry, 10-minute idle expiry, 60 total mutation attempts, 120 reads/12 writes per visitor per minute, four provisions per minute, four in-flight requests/two writes globally within this app. These do not establish six-app shared limits or a production capacity result. Multi-replica identity/fence coordination and operational packaging remain later work.

## Reproduce the source build

Install JDK 21 and Maven 3.9.x. From a clean checkout:

```sh
mvn -DskipTests package
```

This compiles the application and selected test sources. It does **not** execute the controlled native DB scenarios automatically; they are Java main-class checks, not a completed production test campaign. Clean-checkout build evidence is recorded by the maintainer separately.

The runtime guard intentionally accepts only a dedicated synthetic local database with verified TLS: API 3430, MySQL 3431. Supply `MES_SANDBOX=isolated-synthetic`, `MES_DB_URL`, `MES_DB_USER`, `MES_DB_PASSWORD` and `MES_HTTP_PORT` through a private environment. Never remove TLS validation or point the maintenance tool at existing business/production data. Actual secrets, certificates and fixtures are intentionally absent.

## Checks and limits

Selected source checks under src/test illustrate transaction/ACK uncertainty, isolated data, rollback and full visitor cleanup. They require a separately controlled disposable fixture with the project's least-privilege runtime and maintenance roles, a private retirement directory and credentials injected server-side. They must not be run against unrelated databases. Historical complete regression and UI results remain in the private development record; they are not reproduced by a successful package build.

No real identity verification, external integrations, production deployment or formal rollout-stage test campaign is claimed. 

## Licensing

Original application code is published for review with rights reserved. Third-party notices and the PDF font license, where applicable, are preserved. See LICENSE and THIRD_PARTY_NOTICES.md.
