# 5. Audit events written in the same transaction (BEFORE_COMMIT)

**Status:** accepted (supersedes an asynchronous design from sprint 4)

## Context

Every login, transfer and 2FA change must leave an append-only audit record, and only operations
that actually committed may be audited.

## History

1. **`AFTER_COMMIT` + `REQUIRES_NEW` on the request thread.** The request still held its connection
   while asking the pool for a second one. Under the 200-transfer concurrency test, 20 threads
   held all 10 connections and waited for an 11th: **connection pool starvation**.
2. **`AFTER_COMMIT` + `@Async`** on a dedicated pool with a bounded queue. Fixed the starvation,
   but the k6 load test showed the queue filling at ~2,500 req/s: **141,753 of 330,923 transfer
   events (43%) were dropped.**

## Decision

`@TransactionalEventListener(phase = BEFORE_COMMIT)`: the event is inserted in the same
transaction as the operation, right before commit. They commit together or not at all. If the
transaction rolls back (e.g. insufficient funds), the listener never runs.

`audit_events` is append-only: the app role has no UPDATE/DELETE, and a trigger blocks the owner.

## Alternatives considered

- **Async with batched writes**: much higher capacity, but events can still be lost on a crash or
  when load exceeds the batch writer.
- **Transactional outbox** (write in the transaction, ship elsewhere asynchronously): the right
  choice if audit events must reach another system; here they stay in the same database, so the
  outbox table would just be `audit_events` itself.

## Consequences

- **0 lost events** in every load test since (one `TRANSFER_COMPLETED` per transfer, checked by
  `load-tests/run.sh`).
- About −17% throughput versus the lossy async version (1,532 → 1,271 transfers/s at pool 10).
- If the audit insert fails, the operation fails: no money moves without a record.
