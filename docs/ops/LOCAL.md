# Local infrastructure and application handoff

## Endpoints

| Consumer | PostgreSQL | Kafka |
|---|---|---|
| Java process on the host | `localhost:5432/payflow` | `localhost:29092` |
| Compose service | `postgres:5432/payflow` | `kafka:9092` |

Database/application user: `payflow` (not a superuser). A separate bootstrap `postgres` user owns
administration; a separate `payflow_monitor` role has `pg_monitor` access for the exporter. The generated
password is mounted as a Compose secret.

Kafka 4.4 runs in KRaft mode with auto-creation off. Two topics matter: `order-created`, which the outbox
relay publishes to and the payment worker consumes in group `payment-worker`, and `order-created-dlt`, which
receives a message after five failed attempts. The `topic-init` service creates both with three partitions.
Neither can be created on demand: with auto-creation off, a missing `order-created` blocks every order and a
missing `order-created-dlt` silently loses dead letters. One broker and replication factor one are
deliberate **local-only** settings, not high availability.

Local data lives in named volumes. Neither `.local/` nor `.env` is committed. Compose secret files are not
encrypted at rest. The initialization script will not overwrite existing passwords. Changing a password file
does not rotate an existing PostgreSQL role or an existing Grafana admin account. Change those through the
product's supported mechanism, or recreate only a disposable volume.

## Application runtime contract

The application is one Spring Boot process in `payment-pipeline/payment-pipeline`. It targets Java 17
(`java.version` in its POM; the Maven wrapper pins Maven 3.9.11). The image built by `ops/java/Dockerfile` is a
Java 17 JRE, runs as UID/GID 10001 and needs no writable path except `/tmp`.

Spring Boot Actuator with Micrometer Prometheus exposes:

- `/actuator/health/liveness` for process health. Do not include external systems in liveness.
- `/actuator/health/readiness` for ability to serve the service's work.
- `/actuator/prometheus` for scraping. The exposure list is set through
  `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE`; the liveness and readiness groups exist because
  `MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED` is `true`.

Configuration is accepted through the environment, using standard Spring Boot binding, so the platform needs
no application code change: `SERVER_PORT`, `SPRING_KAFKA_BOOTSTRAP_SERVERS`,
`MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE`, `MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED`,
`MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS`, `SERVER_SHUTDOWN`, and `GATEWAY_FAILURE_RATE` (mock gateway failure
probability, 0.0 to 1.0).

`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD` are accepted by Spring
Boot, but the application POM has no PostgreSQL driver, so the app stays on its in-memory H2 default. When the
driver lands, the overlay in `ops/compose/apps.yml` needs those variables, the `postgres_password` secret and a
dependency on Postgres being healthy; the comment at the top of that file lists them.

Use a mock payment gateway only. No real customer data or payment credentials belong in this demonstration.

## Package and run the application in Compose

```sh
export PAYFLOW_IMAGE=payflow/payment-pipeline:local
bash ops/scripts/package-service.sh payment-pipeline/payment-pipeline "$PAYFLOW_IMAGE"
python3 ops/scripts/init-local.py
docker compose -f compose.yml -f ops/compose/apps.yml up -d payment-pipeline
```

`package-service.sh` runs the application's own tests, refuses a missing or ambiguous jar, and builds
`ops/java/Dockerfile` with the jar. The overlay is one service because the application is one module, and it
fails fast if `PAYFLOW_IMAGE` is unset. It replaces Prometheus's config with `ops/monitoring/prometheus-apps.yml`,
which adds `payment-pipeline:8080` on `/actuator/prometheus` as a scrape target.

Verification status: the image build and the application tests run in CI (`containers.yml`), and the Kafka path
was run by hand against a real Kafka 4.4 broker with auto-creation off. The Compose overlay itself has not been
run end to end: treat it as reviewed, not executed.

Role initialization runs only on a new PostgreSQL volume. An older development volume created before this
layout needs a deliberate role migration or a disposable-volume reset. Never reset a volume with data you
need.

The platform selects Kafka 4.4. Run the application's producer and consumer tests against this broker rather
than inferring client compatibility from an open port.
