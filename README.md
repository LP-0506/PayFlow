# Payment Pipeline

[![CI](https://github.com/LP-0506/PayFlow/actions/workflows/ci.yml/badge.svg)](https://github.com/LP-0506/PayFlow/actions/workflows/ci.yml)
[![Security](https://github.com/LP-0506/PayFlow/actions/workflows/security.yml/badge.svg)](https://github.com/LP-0506/PayFlow/actions/workflows/security.yml)
[![CodeQL](https://github.com/LP-0506/PayFlow/actions/workflows/codeql.yml/badge.svg)](https://github.com/LP-0506/PayFlow/actions/workflows/codeql.yml)

Idempotent, crash-safe payment pipeline built to production patterns.

## How it works
POST /orders with an Idempotency-Key header saves the order and an outbox row in one DB transaction.
An outbox publisher sends it to Kafka. A payment worker charges a mock gateway and writes a ledger entry,
then the order becomes PAID. Failures retry with exponential backoff, then go to a dead-letter topic
and the order becomes NEEDS_REVIEW. A reconciliation job compares orders with the ledger.

## Proof
- 100 identical requests, 20 in parallel: exactly 1 order
- Gateway failing: orders reach PAID or the DLQ, none stuck
- Kafka stopped while accepting orders: order still completes after Kafka returns
- Reconciliation: 0 mismatches
- CI: build, tests and CodeQL scan pass on every push

## Honest limits
The gateway is a mock, so "exactly once" here means exactly-once effect through
idempotency and deduplication, not a guarantee from Kafka alone.
Correlation ID appears in HTTP request logs but is not propagated to Kafka consumers.
Latency target (p95 under 200 ms at 50 rps) was not measured.

## How to run
1. Install JDK 17 and Apache Kafka 4.x.
2. Start Kafka: run `kafka-server-start.bat` with `config/server.properties`.
3. In `payment-pipeline/payment-pipeline`, start the app with `mvnw spring-boot:run`.
4. Create an order:
   `POST http://localhost:8080/orders` with header `Idempotency-Key: demo-1`
   and body `{"customerId":"c1","amount":499.00,"currency":"INR"}`
5. Read its status: `GET http://localhost:8080/orders/{id}` (becomes PAID after a few seconds).
6. Check consistency: `GET http://localhost:8080/reconciliation` (expect `mismatchCount: 0`).
