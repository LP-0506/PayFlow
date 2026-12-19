# Verification boundaries

## Evidence categories

| Gate | What it proves | What it does not prove |
|---|---|---|
| Compose config | YAML interpolation and structural validity | Containers can start |
| Real Compose infrastructure | SQL write/restart persistence, pg_dump/pg_restore, actual Kafka producer/consumer, provisioned monitoring | Payment correctness or application integration |
| Application overlay config | The application service and its environment interpolate | That the image builds or the container starts |
| Application build and image | The application's own tests pass and the built image scans clean | That the app runs against the Compose stack |
| Application run (by hand, JDK 17) | Health, order creation, idempotency, reconciliation, metrics endpoints answer as documented | Anything involving Kafka |
| Kafka path (by hand, real Kafka 4.4, auto-creation off) | Outbox to `order-created` to charge to `PAID`, and a forced failure to `order-created-dlt` with `NEEDS_REVIEW` | The Compose stack, or Postgres |
| Real isolated rollout/rollback | Java 17 runtime packaging, API-server manifest validation, readiness, failed rollout detection, undo recovery, restricted admission denial | A production deployment, business readiness, cluster-to-database connectivity or broker authentication |
| Security workflow | Strict repository/app/own-image checks plus visible report-only upstream infrastructure findings for that commit | Clean upstream images, production risk acceptance, branch protection or a permanently secure system |
| Alert rule tests | Synthetic input causes the intended alerts | Live payment failures or notification delivery |

The runtime fixture responds with `fixture: true` and has no payment code. Demo Kubernetes credentials are
deliberately fake. Do not use either as acceptance evidence for the application.

## Repeatable commands

```sh
# Application tests and the jar the image uses:
cd payment-pipeline/payment-pipeline && ./mvnw verify

# Disposable Docker environment only:
bash ops/tests/compose-smoke.sh

# Requires Docker, Java 17, kubectl, Python and the checksum-verified kind helper:
bash ops/tests/build-fixture.sh
docker build -f ops/java/Dockerfile --build-arg JAR_FILE=ops/tests/fixture-out/runtime.jar -t payflow-runtime-fixture:ci .
python3 ops/tests/install-kind.py
export PATH="$PWD/.local/bin:$PATH"
export KUBECONFIG="$(mktemp)"
bash ops/tests/kind-smoke.sh
```

The kind script owns its disposable cluster and removes it on success or failure. It never reads a user's
current cluster configuration. Hosted acceptance uses an isolated kubeconfig and no existing context. Use a
new temporary path for each local run.

Current run results are linked from GitHub Actions. Only a completed successful run at the relevant commit
counts as a pass. Failed and cancelled attempts remain visible; they are not hidden or described as
successful.
