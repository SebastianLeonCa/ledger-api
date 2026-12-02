# Performance

Load testing, query analysis and tuning for `ledger-api`. Every number below comes from a run of
the commands in [Reproduce](#reproduce); raw k6 summaries are written to `load-tests/results/`.

## Summary

| Metric | Value |
| --- | --- |
| Throughput | **~2,500 req/s** (1,271 transfers/s + 1,271 balance reads/s) |
| Transfer latency | p50 **14.9 ms**, p95 **57.0 ms**, p99 **90.9 ms** (goal: p95 < 200 ms) |
| Error rate | **0.00%** (0 non-2xx responses out of ~305k requests) |
| Ledger reconciliation after load | **0 discrepancies** (every run) |
| Audit completeness after load | **1 event per transfer** (every run after the fix below) |
| Line coverage (unit + integration) | **90.6%** (branches 80.2%); CI fails below 80% |

## Environment

| | |
| --- | --- |
| Host | Apple M3 Pro, 11 CPUs, 18 GB RAM, macOS 27 |
| Containers | OrbStack (Docker 29.8.2). API container limited to **2 CPUs / 1 GB**; Postgres 16 and Redis 7 unlimited |
| API | Spring Boot 3.5, Java 21, profile `prod`, HikariCP pool as noted per run |
| Load generator | k6 v2.4.0 on the same host |

Limitations: load generator and system under test share one machine, so absolute numbers are
optimistic compared to a network hop and pessimistic compared to dedicated hardware. Use them to
compare configurations, not as a capacity promise.

## Methodology

`load-tests/transfers.js`, 50 virtual users for 2 minutes (`constant-vus`):

1. **Setup**: create 50 users, each with a PEN account funded with 1,000,000.00.
2. **Each VU logs in once** (like a real app session), then loops: `GET /accounts/{id}` (balance) and
   `POST /transfers` to a random other user with a unique `Idempotency-Key`. Amounts are below the
   step-up threshold.
3. **Rate limits are raised** for the test (via environment variables) because 50 VUs share one IP
   and would otherwise measure the limiter instead of the API. The limiter stays active, so its
   Redis round-trip is included in every request.
4. After each run, `load-tests/run.sh` reconciles the ledger in SQL and checks that the run produced
   exactly one `TRANSFER_COMPLETED` audit event per transfer.

Throughput is computed over the 120 s load phase (k6's own `req/s` also divides by the setup time,
which varies because registration uses BCrypt cost 12).

## Results

### HikariCP pool size

Same image, same data set (growing between runs), pool size as the only change:

| Run | Pool | Transfers/s | req/s | Transfer p50 | p95 | p99 | Balance p95 | Errors |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| pool10 | 10 | **1,271** | **2,543** | 14.9 ms | **57.0 ms** | 90.9 ms | 41.2 ms | 0.00% |
| pool20 | 20 | 1,138 | 2,276 | 15.5 ms | 79.3 ms | 101.2 ms | 52.4 ms | 0.00% |
| pool5 | 5 | 1,147 | 2,294 | 18.0 ms | 53.8 ms | 87.2 ms | 42.3 ms | 0.00% |
| pool10 (repeat) | 10 | 1,223 | 2,447 | 15.9 ms | 58.1 ms | 98.1 ms | 39.2 ms | 0.00% |

- **Decision: keep the default of 10.** It had the best throughput with a p95 equal to the best.
- **20 connections was worse** (−10% throughput, p95 +39%): with a 2-CPU API, more connections
  mean more concurrent transactions contending for the same rows and CPU, not more work done.
- **5 connections queued requests** in the pool: −10% throughput and a higher p50.
- **Run-to-run noise**, measured by repeating pool 10: −3.8% throughput, +1.9% p95. The
  differences above (~10%) are larger than that.

### Audit log: a correctness bug found under load

The first baseline wrote audit events `AFTER_COMMIT` on a separate thread pool (2–4 threads, one
`INSERT` per event, bounded queue). Under load the queue filled up and events were dropped:

| | Transfers committed | `TRANSFER_COMPLETED` events | Lost |
| --- | ---: | ---: | ---: |
| Async audit (before) | 330,923 | 189,170 | **141,753 (43%)** |
| `BEFORE_COMMIT`, same transaction (after) | 152,526 | 152,526 | **0** |

The fix writes the event in the same transaction, right before commit: operation and audit record
commit together or not at all, with no extra connection or queue. Cost, measured with pool 10:

| | Transfers/s | Transfer p95 |
| --- | ---: | ---: |
| Async audit (dropping events) | 1,532 | 42.1 ms |
| Same-transaction audit (no loss) | 1,271 | 57.0 ms |

About −17% throughput for a complete audit trail. The database also grew between those runs (the
first started with 35k postings, the second with 662k), so part of the difference is data volume.

### Login under a burst

All 50 VUs log in during the same second while the first ones are already sending transfers:
login p50 8.3 s, p95 14.8 s. BCrypt cost 12 takes about 250 ms of CPU on purpose, and 50 of them
share 2 CPUs with the payment traffic. In production, login is limited to 10 per minute per IP,
and sessions last 15 min (access) / 7 days (refresh), so logins are rare compared to payments. No
change made; documented as a known cost of the password hashing strength.

## Query analysis (`EXPLAIN ANALYZE`)

Run after the load tests, with 402k postings, 201k journal entries and 120k audit events:

| Query | Plan | Time |
| --- | --- | ---: |
| Account history, page of 51 (account with 7,499 postings) | Index Scan **Backward** on `(account_id, created_at, id)`, no sort | 0.34 ms |
| Deferred trigger: sum of one journal entry | Index Scan on `postings_journal_entry_idx` | 0.08 ms |
| `SELECT ... FOR UPDATE` of an account | Index Scan | 0.08 ms |
| User activity, page of 51 | **Index Only Scan** Backward on `(actor_id, created_at, id)` | 0.05 ms |
| `GET /accounts` (a user's accounts) | **Seq Scan** + Sort | 0.11 ms (73 rows) |

**Finding:** `GET /accounts` and the duplicate check when opening an account did a sequential
scan. The unique index on `(user_id, currency)` is *partial* (`WHERE type = 'USER'`), and these
queries don't include that predicate, so Postgres can't use it. Measured inside a transaction that
inserted 100,000 accounts and was then rolled back:

| Query (100k accounts) | Before (Seq Scan) | After `V7`: index on `(user_id, created_at)` |
| --- | ---: | ---: |
| List a user's accounts | 23.1 ms | **0.031 ms** |
| Account exists for user + currency | 13.0 ms | **0.012 ms** |

## Reproduce

```bash
./scripts/generate-dev-keys.sh      # once: dev keys in .env
docker compose up -d --build        # API + Postgres + Redis
brew install k6
./load-tests/run.sh 10 pool10       # pool size, label → load-tests/results/pool10.json
```

`run.sh` restarts the API with the given pool and raised rate limits, runs k6, reconciles the
ledger and verifies audit completeness.
