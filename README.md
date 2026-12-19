# Payment Pipeline

[![CI](https://github.com/LP-0506/PayFlow/actions/workflows/ci.yml/badge.svg)](https://github.com/LP-0506/PayFlow/actions/workflows/ci.yml)
[![Security](https://github.com/LP-0506/PayFlow/actions/workflows/security.yml/badge.svg)](https://github.com/LP-0506/PayFlow/actions/workflows/security.yml)
[![CodeQL](https://github.com/LP-0506/PayFlow/actions/workflows/codeql.yml/badge.svg)](https://github.com/LP-0506/PayFlow/actions/workflows/codeql.yml)

Idempotent, crash-safe payment pipeline built to production patterns.

## How it works

`POST /orders` with an `Idempotency-Key` header saves the order and an outbox row in one database
transaction. An outbox relay publishes the order to Kafka on `order-created`. The payment worker charges a
mock gateway, writes a ledger entry and moves the order to `PAID`. A failed charge is retried five times with
exponential backoff (1s, 2s, 4s, 8s, 10s) and then dead-lettered to `order-created-dlt`, and the order becomes
`NEEDS_REVIEW`. A scheduled reconciliation job compares orders against the ledger and reports mismatches.

The order API, outbox relay, payment worker and reconciler run in one Spring Boot process. The
order-service / payment-worker / reconciler split in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) is the target
design, not the current code.

## Proof

Every claim here was run. Commands and evidence are in [docs/ops/VERIFICATION.md](docs/ops/VERIFICATION.md).

- `./mvnw verify` on a fresh clone with JDK 17: 20 tests, 0 failures, including an embedded-Kafka
  end-to-end test on `order-created`, duplicate-message, retry and dead-letter, payment-worker and
  reconciliation tests.
- 100 identical requests, 20 in parallel, against the running app: 1 order (one 201, ninety-nine 200s,
  one order id).
- Against a real Kafka 4.4 broker with topic auto-creation off: an order reached `PAID` about 4.5 seconds
  after the POST, with one charge and `GET /reconciliation` reporting 0 mismatches.
- Same broker, mock gateway forced to fail: the order reached `NEEDS_REVIEW` after the retries and the
  message arrived on `order-created-dlt`.
- CI runs build, tests, CodeQL, gitleaks and a Trivy image scan on every push.

## Honest limits

- The gateway is a mock, so "exactly once" here means exactly-once effect through idempotency and
  deduplication, not a guarantee from Kafka alone.
- The application has no PostgreSQL driver. It runs on in-memory H2 and loses data on restart; Compose
  starts Postgres but the app does not use it yet.
- The charge and the ledger entry are not one transaction, so a crash between them can cause a repeat
  charge on redelivery.
- Correlation IDs appear in HTTP logs but are not propagated to Kafka consumers.
- Latency target (p95 under 200 ms at 50 rps) has not been measured.
- `/api/dashboard` is requested by the static dashboard page and no controller serves it yet.
- Remaining gaps: [docs/ops/KNOWN_GAPS.md](docs/ops/KNOWN_GAPS.md).

## Run it

Needs JDK 17. Docker is only needed for the full stack.

### Fastest path: the app on its in-memory database

```sh
cd payment-pipeline/payment-pipeline
./mvnw spring-boot:run
```

The wrapper downloads Maven 3.9.11 itself; there is nothing else to install. Then in another shell:

```sh
curl http://localhost:8080/health
# {"orders":0,"status":"UP"}

curl -X POST http://localhost:8080/orders \
  -H 'Idempotency-Key: demo-1' -H 'Content-Type: application/json' \
  -d '{"customerId":"c1","amount":499.00,"currency":"INR"}'
# 201 with status PENDING. Repeat the call: 200 with the same id.

curl http://localhost:8080/orders/<id>          # PENDING on this path: no broker is running
curl http://localhost:8080/reconciliation       # {"mismatches":[],"mismatchCount":0}
curl http://localhost:8080/actuator/health      # UP, with liveness and readiness groups
curl http://localhost:8080/actuator/prometheus  # metrics for Prometheus
```

Orders stay `PENDING` here because nothing consumes `order-created`. Use the full stack to see them reach
`PAID`.

### Full stack: Kafka, Postgres, the app and monitoring

```sh
python3 ops/scripts/init-local.py
docker compose up -d --wait postgres kafka postgres-exporter prometheus grafana
docker compose run --rm topic-init

export PAYFLOW_IMAGE=payflow/payment-pipeline:local
bash ops/scripts/package-service.sh payment-pipeline/payment-pipeline "$PAYFLOW_IMAGE"
docker compose -f compose.yml -f ops/compose/apps.yml up -d payment-pipeline
```

The init script writes the local secret files and prints no values; Compose fails without them. Then the same
`curl` calls on `http://localhost:8080`, and an order reaches `PAID` within a few seconds. Grafana is at
http://localhost:3000 (password in `.local/secrets/grafana_password`), Prometheus at http://localhost:9090.

Ports, secret handling and the runtime contract are in [docs/ops/LOCAL.md](docs/ops/LOCAL.md).
