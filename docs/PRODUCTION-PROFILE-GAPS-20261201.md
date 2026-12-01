# Prepared production-demo source and remaining release gates

The separate production-demo and isolated rehearsal profiles are implemented in source. They do not bypass the original native or disposable-container guards. Exact deployment configuration, real access verification and secret delivery must still be frozen and tested before release.

The new durable owner/context control removes single-process BFF map dependence. APIs retain a single active process per application, protected by the exclusive external journal lock. The migration job uses a distinct identity, stages readiness and requires separately reviewed grants before activation. An offline epoch transition retires old application-demo scopes and preserves external history; renewal is explicit rather than an automatic transfer of old content.

The new test sources are restricted to fixed isolated rehearsal databases. Source builds and pure contract checks are distinct from a formal real-DB campaign. Existing and new functional, permission, concurrent, rollback, outage, TLS, restore and resource cases must execute on the frozen candidate, with defects fixed and rechecked before security review, rehearsal and any operational rollout.

Connection, memory, PDF, request and cleanup budgets require actual measurement alongside the existing service. Per-app limits are not a shared six-app capacity guarantee. No credentials, certificates, customer data, raw evidence, deployment identity or internal execution metadata are published here.
