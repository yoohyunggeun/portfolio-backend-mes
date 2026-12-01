# Manufacturing execution API

Material/finished masters, production release and consumption, good/defect results, completion and immutable quantity journals.

This is a sanitized **dev** source publication for a portfolio project. It does not contain production deployment configuration, credentials, customer records, private SQL dumps, raw evidence or the original private development history. No main release is published here.

## Current implementation

Java 21, Spring Boot 4.1.3 and MySQL 8.4. Flyway and Connector/J follow the Spring Boot dependency management. All database access is scoped by the authenticated organization/project. Mutations use current permissions, optimistic versions and idempotency keys. Archive, restore and permanent deletion have different data-retention semantics.

Visitor workspaces receive independent synthetic actors/data. Admission uses bounded active spaces, write attempts, rate limits, fixed hard/idle expiry and durable leases. Domain writes and whole-space cleanup share the same DB row fence. An external epoch/retirement journal blocks revival of a retired workspace after restoring an older DB. Whole visitor cleanup differs from ordinary record deletion.

Development defaults are per app: four active spaces, 30-minute hard expiry, 10-minute idle expiry, 60 total mutation attempts, 120 reads/12 writes per visitor per minute, four provisions per minute, four in-flight requests/two writes globally within this app. These do not establish six-app shared limits or a production capacity result. Durable owner/context issuance is prepared for multiple trusted BFF instances; each application still requires one API process holding its exclusive journal lock. Selected local Docker minimum observations are summarized below. The new production-demo profile is prepared in source and awaits its separate formal database, integration and release campaign.

## Reproduce the source build

Install JDK 21 and Maven 3.9.x. From a clean checkout:

```sh
mvn -DskipTests package
```

This compiles the application and selected test sources. It does **not** execute the controlled native DB scenarios automatically; they are Java main-class checks, not a completed production test campaign. Clean-checkout build evidence is recorded by the maintainer separately.

The default native-mode guard accepts only a dedicated synthetic local database with verified TLS: API 3430, MySQL 3431. Supply `MES_SANDBOX=isolated-synthetic`, `MES_DB_URL`, `MES_DB_USER`, `MES_DB_PASSWORD` and `MES_HTTP_PORT` through a private environment. Never remove TLS validation or point the maintenance tool at existing business/production data. Actual secrets, certificates and fixtures are intentionally absent.

## Checks and limits

Selected source checks under src/test illustrate transaction/ACK uncertainty, isolated data, rollback and full visitor cleanup. They require a separately controlled disposable fixture with the project's least-privilege runtime and maintenance roles, a private retirement directory and credentials injected server-side. They must not be run against unrelated databases. Historical complete regression and UI results remain in the private development record; they are not reproduced by a successful package build.

No real identity verification, external integrations, production deployment or formal rollout-stage test campaign is claimed. 

## Licensing

Original application code is published for review with rights reserved. Third-party notices and the PDF font license, where applicable, are preserved. See LICENSE and THIRD_PARTY_NOTICES.md.

## Retirement-fence follow-up

The intermediate dev source used only space IDs in its external journal. The final implementation also retains the visitor hash, so a retired generation cannot receive a new blank space when an older restored DB has no metadata row. Existing legacy journal entries are mapped only when their real metadata is available. Unknown mappings fail closed unless an explicit external epoch and fixed issuedAt floor retire the old epoch; old contexts then require an explicit new experience. No raw credentials or visitor keys are stored in that journal.

The selected VisitorRetirementChecks covers the missing-row case, component restart, old ACTIVE metadata restoration, no write-budget reset and explicit new-generation behavior, using only new owned spaces. It does not constitute a full backup/restore campaign. The source publication remains dev-only with no production configuration.

## Local Docker minimum observations

The prepared source was built and exercised with isolated synthetic local containers. Selected startup, TLS, configuration, UI and cleanup flows were observed, followed by idle normal shutdown and restart. Taskflow has explicitly limited UI coverage. These are local minimum observations, not full regression, active-request draining, backup recovery, capacity/security certification or production readiness.

See [the short scope note](docs/LOCAL-CONTAINER-VALIDATION-20261201.md). Execution records and environment metadata stay private; this repository contains source-oriented explanations only. The earlier preparation-only status is historical, not the current observation summary.

Stage5 production-equivalent preparation remains open: an explicit runtime profile, real approved-access integration, reviewed database/migration setup and deployment configuration must be fixed before formal stage6 testing. See [remaining configuration work](docs/PRODUCTION-PROFILE-GAPS-20261201.md). Do not bypass the current local-only guards. No production release or registry image is published.

## Production-demo profile preparation

The explicit production and isolated rehearsal profiles retain verified database-hostname TLS, fixed application-only schema/account names, file-delivered secrets and unchanged native-mode guards. Migration uses a separate identity and stages metadata before an administrator reviews grants and explicitly enables API readiness. An offline epoch-transition job and separate persistent journals fence old or restored visitor generations.

A gateway-only durable binding resolves concurrent first visits to one context. Explicit renewal compares the previous context and reuses a stable request key. Cookie recovery reads existing identity metadata without creating a space. Domain APIs verify the trusted gateway, current owner/context and actor-session scope before the existing permissions and idempotent command handling. The external frontend must validate the real current access session before every proxy request; browser-provided owners are not trusted.

Source packaging, selected test compilation and bounded source-contract checks passed. New fixed-rehearsal control and domain test programs are prepared but their formal database campaign is pending. Domain programs explicitly reset independent minute windows and are not capacity or complete UI evidence. Production routing, secrets, migration/restore rehearsals and all release gates remain separate. This dev preparation update is not a production release or a successful formal campaign.

## Supported framework candidate

This dev candidate moves to the supported Spring Boot 4.1 patch line. The official Jackson 2 compatibility module temporarily preserves existing JSON contracts and approval canonicalization; it is deprecated and requires migration review before a future framework upgrade. Jackson 3 may remain a transitive library dependency and is not the selected HTTP converter. Review dependency vulnerabilities and support dates before release.

Readiness validates the exact candidate migration versions and rejects failed or unexpected history entries. Native bootstrap and migration commands keep their explicit native baseline; isolated container and production profiles require their matching additional migration.

Source packaging and selected pure checks are separate from the ongoing isolated database, HTTP, UI, restore and resource campaign. Partial observations must not be interpreted as a completed six-application campaign, security clearance or operating release. Existing failures and rechecks are retained privately.
