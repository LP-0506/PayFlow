# Known gaps (verification status)

Last reviewed: 2026-12-19. This note records what has not been proven yet. It is a status note, not a bug
report.

## The Compose stack is not exercised end to end
`KafkaEndToEndTest` runs the outbox relay, the worker and the ledger check against an embedded broker on
`order-created`, and `FailureHandlingTest` and `DuplicateMessageTest` cover retries and dead letters. By hand,
against a real Kafka 4.4 broker with auto-creation off, an order reached `PAID` in about 4.5 seconds and a
forced gateway failure landed on `order-created-dlt` after five retries. What no automated test does is start
the application container from `ops/compose/apps.yml` against `compose.yml`.

## No PostgreSQL driver in the application
The application POM has no PostgreSQL driver, so the app runs on in-memory H2 and loses data on restart.
Compose starts Postgres, but the app cannot connect to it, and the application overlay therefore does not set
the datasource variables. Adding the driver is an application change; `docs/ops/LOCAL.md` records what the
overlay needs once it lands.

## Charge and ledger are not one transaction
The payment charge happens before the ledger entry is saved, and the two are not in one transaction. A crash
between them can cause a repeat charge on redelivery.

## Payment-domain metrics do not exist
The application exports HTTP, JVM, Hikari and Kafka-client metrics. It does not export orders accepted,
duplicates blocked, dead-letter depth, retry rate or reconciliation mismatches, so the dashboard and the
alerts use only the metrics that exist. Dead-letter or stuck-order alerting needs application metrics first.

## The dashboard page has no endpoint
`src/main/resources/static/dashboard.html` requests `/api/dashboard` and no controller serves that path.

## Kubernetes rollout is proven with a fixture, not the application image
`ops/tests/kind-smoke.sh` rolls out `payflow-runtime-fixture`, a stand-in that answers every path with a
static body. The manifests, the probe paths, the failed-rollout detection and the rollback helper are
validated against a real cluster; a rollout of the real application image is not.

## Repository settings
The main branch is not protected, although the roadmap says it is. This is a repository admin setting.
