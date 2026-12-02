# 2. Pessimistic row locks (`SELECT ... FOR UPDATE`) in ascending id order

**Status:** accepted

## Context

Two concurrent transfers from the same account must not both read the same balance and spend it
twice. Transfers lock two accounts, so concurrent A→B and B→A transfers can deadlock if each locks
"its" source first.

## Decision

Transfers and deposits run in one transaction that locks the involved accounts with
`SELECT ... FOR UPDATE`, **always in ascending id order** (`AccountLocker`). The balance check
happens after the lock. `@Version` stays on `Account` as a safety net in case some future code path
updates an account without the lock.

## Alternatives considered

- **Optimistic locking only (`@Version` + retry)**: no blocking, but under contention on a hot
  account most attempts fail and retry. Retries must be idempotent and bounded, which pushes
  complexity into every caller. Better when conflicts are rare.
- **`SERIALIZABLE` isolation**: correct, but every conflict becomes a serialization failure to retry,
  with the same problem as above and less control over which rows conflict.
- **A single global lock or queue per account**: simple but serializes unrelated work.

## Consequences

- `TransferConcurrencyIT` runs 200 transfers on 20 threads across 10 accounts, mixing A→B and B→A,
  10 times per build: **0 deadlocks**, money conserved, no negative balance, 0 reconciliation
  discrepancies.
- Under load (50 users, ~1,270 transfers/s) transfer p95 was 57 ms with 0 errors.
- `SYSTEM_FUNDING` is a hot row: all deposits in a currency queue on it. Acceptable for simulated
  deposits; a real system would shard it or batch.
