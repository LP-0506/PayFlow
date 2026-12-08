# Known gaps (verification status)

Last reviewed: 2026-12-08. This note records what has not been proven yet. It is a status note, not a bug report.

## Kafka path is not covered by a test
The outbox publisher, the 5-retry then DLQ flow and the ledger check that makes redelivery safe are wired as designed. No automated test exercises them end to end yet. Test dependencies (Spring Boot test, Spring Kafka test) are on main.

## Kubernetes probes and /health
The manifests in ops/kubernetes/base expect /actuator/health/liveness and /actuator/health/readiness. The application does not include Spring Boot Actuator, and a custom /health endpoint does not satisfy those probe paths.

## Charge and ledger are not one transaction
The payment charge happens before the ledger entry is saved, and the two are not in one transaction. A crash between them can cause a repeat charge on redelivery.

## Local-only configuration
Application configuration targets H2 and localhost. Production-like settings are not defined yet.

## Repository settings
The main branch is not protected, although the roadmap says it is. This is a repository admin setting.
