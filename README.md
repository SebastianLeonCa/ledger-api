# ledger-api

[![CI](https://github.com/SebastianLeonCa/ledger-api/actions/workflows/ci.yml/badge.svg)](https://github.com/SebastianLeonCa/ledger-api/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-blue)
![Spring Boot 3.5](https://img.shields.io/badge/Spring%20Boot-3.5-brightgreen)
![Coverage 90%](https://img.shields.io/badge/line%20coverage-90%25-brightgreen)
[![License: MIT](https://img.shields.io/badge/license-MIT-lightgrey)](LICENSE)

A payments REST API built like a real fintech backend: a **double-entry ledger** where money can't
appear or disappear, **idempotent** transfers that survive retries, **concurrency-safe** balances,
**HMAC-signed** server-to-server requests, **TOTP 2FA** with step-up auth for large transfers, and
an **append-only audit log**. Load-tested at ~2,500 req/s with 0 errors and 0 balance discrepancies.

**Live demo:** <https://sebastianleon-ledger-api.onrender.com/swagger-ui.html>
(login with `demo@ledger-api.dev` / `demo-password-2027`, fake money; runs on a free instance that sleeps when idle, so the first request can take about a minute)

## Architecture

```mermaid
flowchart LR
  client[Mobile / web client] -->|JWT| api
  partner[Partner backend] -->|HMAC-signed| api
  subgraph api[ledger-api · Spring Boot]
    direction TB
    filters["RequestId → HMAC → JWT → Rate limit"] --> controllers[Controllers]
    controllers --> idem[Idempotency]
    idem --> services["Ledger · Accounts · Auth/2FA"]
    services --> audit[Audit log]
  end
  api -->|"FOR UPDATE, ACID transactions"| pg[(PostgreSQL 16)]
  api -->|"rate-limit buckets, HMAC nonces, MFA challenges"| redis[(Redis 7)]
  api -.->|OTLP metrics| grafana[Grafana Cloud]
```

A transfer is one database transaction: lock both accounts in id order, validate, write a journal
entry with postings that sum to 0, update the cached balances, write the audit event, and store the
response under the `Idempotency-Key`. If any step fails, nothing is written.

## Key decisions

| Decision | Why | ADR |
| --- | --- | --- |
| Double-entry ledger, append-only postings, money as `long` minor units | Every balance is explainable and verifiable; reconciliation finds any drift | [0001](docs/adr/0001-double-entry-ledger.md) |
| `SELECT ... FOR UPDATE` in ascending id order | No double spend, no deadlocks (A→B and B→A in parallel) | [0002](docs/adr/0002-pessimistic-locking.md) |
| Idempotency keys in Postgres, committed with the operation | A retry can never charge twice, even after a crash | [0003](docs/adr/0003-idempotency-in-the-database.md) |
| Modular monolith by domain | Transfer + idempotency + audit commit atomically | [0004](docs/adr/0004-modular-monolith.md) |
| Audit events in the same transaction | The async version lost 43% of events under load | [0005](docs/adr/0005-audit-log-in-the-same-transaction.md) |

## Features

- **Auth**: register/login with BCrypt (cost 12), RS256 JWT access tokens (15 min), rotating refresh tokens with reuse detection (reusing a rotated token revokes the whole session family), temporary lockout with exponential backoff.
- **2FA**: TOTP (RFC 6238) with ±1 step window and anti-replay, 10 one-time recovery codes, two-step login with an opaque single-use challenge (max 5 attempts).
- **Ledger**: accounts in PEN/USD, deposits, transfers, cursor-paginated history, SQL reconciliation.
- **Safety**: `Idempotency-Key` on every money movement; step-up TOTP for transfers above 1,000.00; HMAC-SHA256 request signing for API clients (±5 min window, Redis nonces, constant-time comparison, AES-GCM encrypted secrets); rate limiting with Bucket4j on Redis.
- **Defense in depth**: the app connects with a database role that cannot UPDATE/DELETE postings, journal entries or audit events; triggers block even the owner role.
- **Errors**: RFC 7807 `application/problem+json` with a stable `code`.
- **Observability**: JSON logs with `X-Request-Id` on every line, metrics (`transfers_total`, `transfers_failed_total{reason}`, `transfer_duration_seconds`) pushed to Grafana Cloud over OTLP and available to Prometheus on an internal port, public `/health`.

## Quickstart

Requirements: Docker and OpenSSL.

```bash
./scripts/generate-dev-keys.sh   # once: creates .env with local-only keys
docker compose up -d --build     # migrations, then API + Postgres 16 + Redis 7
open http://localhost:8080/swagger-ui.html
```

The local stack also creates the demo account above. Try the full flow with [docs/api.http](docs/api.http).

For development with your changes (requires Java 21):

```bash
docker compose up -d postgres redis
./mvnw spring-boot:run           # profile: local, reads .env
```

## Performance

50 concurrent users for 2 minutes against the API container (2 CPUs), each logging in once and then checking a balance and transferring with a unique `Idempotency-Key`:

| Metric | Result |
| --- | --- |
| Throughput | ~2,500 req/s (1,271 transfers/s) |
| Transfer latency | p50 14.9 ms · p95 **57.0 ms** · p99 90.9 ms |
| Errors | 0.00% |
| Ledger reconciliation after load | 0 discrepancies |
| Audit completeness | 1 event per transfer |

Found and fixed under load: an audit log dropping 43% of events, and a sequential scan on `accounts` (23.1 ms → 0.031 ms at 100k accounts with a new index). HikariCP pool sizes 5/10/20 were measured; 10 performed best. Details: [docs/performance.md](docs/performance.md).

## Observability

Production metrics in Grafana Cloud (pushed over OTLP), from the importable dashboard in [`docs/grafana/`](docs/grafana/ledger-api-dashboard.json): committed vs rejected transfers, rejections by error code, transfer latency p50/p95/p99, HTTP p95 per endpoint, 5xx rate and JVM heap. Login and register take seconds on purpose: BCrypt cost 12 on the free instance's 0.1 CPU.

![Grafana dashboard for ledger-api in production](docs/images/grafana-dashboard.png)

Every log line is JSON with the request's `X-Request-Id`, so a client-reported id leads straight to the matching logs.

## Tests

```bash
./mvnw verify
```

Unit tests, property-based tests (jqwik), and integration tests against real Postgres and Redis (Testcontainers), including a 200-transfer concurrency test repeated 10 times, 10 parallel requests with the same idempotency key, replayed HMAC signatures, a fixed-clock two-step login, and database-level append-only checks. Line coverage is 90%; the build fails below 80%.

## Tech stack

Java 21 · Spring Boot 3.5 (Web, Security, Data JPA, Validation, Actuator) · PostgreSQL 16 + Flyway · Redis 7 · Bucket4j · Micrometer/Prometheus · springdoc-openapi · JUnit 5, Mockito, jqwik, Testcontainers, RestAssured, JaCoCo · k6 · Docker, GitHub Actions, Render + Neon + Upstash, Grafana Cloud.

## Project layout

```text
src/main/java/com/sebastianleon/ledger/
├── auth/       login, JWT, refresh tokens, TOTP 2FA, lockout
├── accounts/   accounts and supported currencies
├── ledger/     journal entries, postings, transfers, deposits, history, reconciliation, step-up
├── security/   security config, HMAC signing, idempotency, rate limiting
├── audit/      append-only audit log and /me/activity
├── common/     RFC 7807 errors, Money, pagination cursor, request id
├── migration/  Flyway runner for the deploy step
└── demo/       demo data for the public Swagger
src/main/resources/db/migration/   V1…V7 (plain SQL)
load-tests/     k6 script and reproducible runner
docs/           ADRs, performance, deploy guide, api.http
```

## Deploy

Every push to `main` that passes CI deploys to Render (free tier, no credit card) with Neon and Upstash. The container runs the Flyway migrations before starting; if they fail, the previous version keeps running. Secrets live only in Render, and metrics are pushed to Grafana Cloud. See [docs/deploy.md](docs/deploy.md).

## License

[MIT](LICENSE)
