# Historical local container preparation note

Before a Docker engine was available, only source packaging and bounded configuration parsing were checked. At that checkpoint, actual image/runtime checks had not run. The later [local minimum scope note](LOCAL-CONTAINER-VALIDATION-20261201.md) supersedes that status without turning it into a full campaign or production-readiness claim.

The repository provides a digest-pinned Dockerfile, fixed Java readiness probe and explicit SHA build-context helper. Build only a context materialized by `docker/BuildContext.java` against `docker/context-files.sha256`, rather than sending private working directories to a build daemon. Credentials, certificates and database fixtures are not supplied.

The explicit local validation profile keeps separate runtime and maintenance credentials, verified TLS and durable retirement-state checks. Its initializer is fresh-fixture-only; unknown or partial state fails closed. Read the source and [remaining production-equivalent configuration work](PRODUCTION-PROFILE-GAPS-20261201.md) before adapting any environment. Do not remove guards or point this tool at unrelated data.
