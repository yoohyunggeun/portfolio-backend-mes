# Stage 5 disposable container preparation — 2026-12-01

## Current status

Configuration and packaging preparation implemented. Fresh copied-source Maven packaging PASS; no existing runtime JAR was replaced. Per application: 12 configuration guard cases and 10 bounded UTF-8/file parsing cases PASS on the existing Windows JDK. Six explicit build contexts match their source SHA manifests; traversal, hash mismatch and duplicate paths are rejected before creating output.

**Docker image build/run, Linux UID/file permissions, container DB/TLS, migration/grants, HTTP/UI, shutdown and volume/fence recovery: NOT_RUN.** Docker/Podman and WSL are unavailable on the current PC. No installation, host feature changes or production substitute was performed. Stage 6 formal developer campaign and production deployment remain NOT_RUN. Stage 4 results are historical evidence, not container validation.

## Isolation contract

Select one app profile at a time, in a new `portfolio-demo-stage5-mes` Compose project. Only the frontend may publish a loopback host port; API and DB publish none. Internal API is `mes-api:8080`; new MySQL DNS is `demo-mysql:3306`, TLS SAN must match. No existing database, secret, certificate, tenant or native process is reused.

`DEMO_RUN_MODE=container-validation-v1` is mandatory. Default unset mode retains the original exact loopback guard. Unknown mode, raw credential configuration, Spring/server override environment and unsupported JVM override environment are rejected. Container runtime accepts no application arguments. Only `--container-init` enters the dedicated fresh-fixture initializer; original bootstrap/migrate arguments are denied.

The runtime fixes its schema, username and JDBC URL in source. TLS uses VERIFY_IDENTITY, public-key retrieval false, UTC, fixed PKCS12 truststore `/run/tls/demo-trust.p12`, and no system-truststore fallback. Passwords are JDBC properties, never URL fields or process arguments.

| Input | Exact path |
| --- | --- |
| Runtime password FILE | `/run/secrets/mes-runtime-password` |
| Maintenance password FILE | `/run/secrets/mes-maintenance-password` |
| Gateway token FILE | `/run/secrets/mes-gateway-token` |
| Truststore password FILE | `/run/secrets/demo-truststore-password` |
| Initializer-only DB_ROOT_PASSWORD_FILE | `/run/secrets/demo-root-password` |
| Fixture UUID | `/run/config/fixture-id` |
| App epoch | `/run/config/mes-epoch` |
| Not-before floor | `/run/config/mes-not-before` |

Secrets must be fresh 32 random bytes encoded as 43 base64url characters. Accept one trailing LF/CRLF, never trim meaningful spaces. Missing, malformed UTF-8, symlink, multiline or oversized files fail closed. Floor is canonical Instant text, initially `1970-01-01T00:00:00Z`. Paths are fixed, not arbitrary user input. File bind mounts are read-only; Compose file-source uid/gid/mode declarations alone do not prove effective permissions.

## Initialization, roles and fence

`--container-init` connects only to the fixed disposable server using the initializer root FILE. It obtains a named DB lock. An existing schema must have the same READY fixture UUID/mode and existing journal, otherwise it is refused. Existing READY validation does not rerun DDL/grants/seed. Fresh empty schema is migrated first, then receives BUILDING marker, separate runtime/maintenance users, the explicit copied least-privilege grants, a new journal (file and directory force), and READY marker. MySQL DDL is not atomic: a partial schema is intentionally refused, never automatically repaired/dropped/reinitialized.

No shared A/B sample organizations or sessions are seeded. Visitor templates are allocated only through the unchanged visitor gateway contract. Runtime receives no root file and rejects root FILE configuration. Marker grants add SELECT only. `src/main/resources/container/runtime-grants.sql` is copied from the existing explicit Bootstrap and enable-demo grants; changing account host to `%` is limited to the new unpublished isolated network and REQUIRE SSL. Runtime journal/fact restrictions remain distinct from maintenance cleanup privileges.

Persist `/var/lib/demo-retirement` as an app-specific writable volume outside DB backup. Runtime never recreates a missing retirement journal. Existing epoch/visitorHash fences and not-before floor remain required across restart/restore. Initialization and runtime volume ownership must be checked on the actual image, not inferred from Dockerfile.

## Image and context

Official Maven/Temurin Java 21 image manifest digests are recorded in `docker/image-pins.safe.json`. Runtime copies only the built application JAR and fixed Java readiness probe, runs as UID/GID 10001, uses exec-form Java/PID1 and SIGTERM. Compose must additionally set read-only root, `/tmp` tmpfs 64 MiB, cap-drop ALL, no-new-privileges, PID limit96 and 30s stop grace. Heap limits are conservative initial configuration, not measured capacity guarantees.

**Build only a materialized context**, never the original repository directory. From an installed Java 21 JDK:

```
java docker/BuildContext.java <repository-root> <new-context-name>
```

This verifies the exact `docker/context-files.sha256` inventory and creates a new `.local/container-contexts/<name>` directory without `.git`, existing `.local`, evidence, logs, credentials or target output. It refuses overwrite. Compose build.context must point to that frozen directory. `.dockerignore` is defense in depth; actual Docker context/image canary inspection is still required. Refresh the explicit manifest after an intentional source change and use a new context name.

Readiness CMD: `java -Xms8m -Xmx16m -cp /opt/app/health Healthcheck`. Probe uses only fixed localhost8080/health/ready, no credentials, redirects or user URL. `/health/live` remains separate. Existing readiness checks still validate exact Flyway migration count.

## Required implementation validation once engine exists

| Case | Required evidence | Current |
| --- | --- | --- |
| C01 | Digest image build; inspect user, layers/history, no secrets/source/private canary | NOT_RUN |
| C02 | Root RO, tmpfs, UID10001 readable RO secrets, writable owned retirement volume | NOT_RUN |
| C03 | Fresh selected schema init, idempotent READY validation; unknown/partial fixture refusal | NOT_RUN |
| C04 | Valid TLS; wrong CA/SAN, plaintext and missing secret refusal | NOT_RUN |
| C05 | Runtime least privilege and maintenance cleanup separation | NOT_RUN |
| C06 | Health ready/live, DB outage/recovery without leaking configuration | NOT_RUN |
| C07 | Visitor allocation/read/write/close in fresh scope only; external fence persists restart | NOT_RUN |
| C08 | SIGTERM drain/stop timeout, no late committed mutation after cleanup | NOT_RUN |
| C09 | Selected-app frontend synthetic auth/context/role/report/PDF where applicable | NOT_RUN |
| C10 | Original native process/JAR and original data unchanged | No changes issued; final metadata recheck pending |

No public image push. Stage 5 public dev may publish statically checked preparation source with image/runtime NOT_RUN clearly stated; source publication is not runtime validation. Existing stage4 history, failures and source mapping are preserved.

## Sources

- [Compose container specification](https://docs.docker.com/reference/compose-file/container-spec/)
- [Compose file secrets](https://docs.docker.com/reference/compose-file/container-spec/#secrets)
- [Adoptium container images](https://adoptium.net/installation/containers/)
- [Connector/J security properties](https://dev.mysql.com/doc/connector-j/en/connector-j-connp-props-security.html)
