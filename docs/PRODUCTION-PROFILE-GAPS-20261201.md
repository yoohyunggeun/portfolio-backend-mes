# Production-equivalent configuration still required

The current explicit container-validation mode is for isolated synthetic local use. Its endpoint, namespace, credential-file and environment-marker guards must not be bypassed to reach an existing system. Local minimum observations are not production-deploy-ready evidence.

## Source and job work

- Add a separately reviewed production-demo runtime profile with exact allowed database/certificate-hostname and isolated namespace/account mappings. Keep verified TLS and current local guards. Changing environment values alone does not implement this profile.
- Provide an authorized provisioning/migration path using an appropriate deployment identity. The disposable initializer is not a production upgrade tool. Keep migration credentials out of APIs, and define schema drift, upgrade and rollback handling.
- Add the real approved-access and transport configuration for the chosen frontend placement. Preserve server-side visitor, scope and role validation; do not trust browser-provided identities or assume internal service DNS and mounted files exist on an external frontend platform.
- Decide whether single-instance operation and explicit new experience after an access-session change are retained. Overlapping replicas or shared issuance require additional coordination; they are not supplied by copying a volume or signing key.

## Configuration and campaign work

Review certificate trust, secret delivery/rotation, effective file permissions, private networking, persistent retirement state and restore fencing before deployment. Freeze resource/connection budgets, the exact software/configuration candidate and both existing and new scenarios before formal stage6 testing. Idle restart observations are not a recovery or capacity campaign.

This note describes remaining work; it does not implement a production adapter, select actual environment values, authorize operational access or announce a release.
