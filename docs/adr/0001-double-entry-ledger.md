# 1. Double-entry ledger with immutable postings

**Status:** accepted

## Context

A payments API must never create or lose money, and must be able to explain every balance. Storing
only a mutable `balance` column makes both hard: a bug or a race silently corrupts it and there is
no history to reconstruct it from.

## Decision

- Every movement is a `journal_entry` with two or more `postings` whose amounts sum to exactly 0
  (−100 from A, +100 to B). Money is a `long` in minor units plus an ISO 4217 currency.
- `accounts.balance` is a cache of the sum of the account's postings, updated in the same
  transaction as the postings.
- Postings and journal entries are append-only; corrections are reversal entries.
- Simulated deposits come from a `SYSTEM_FUNDING` account per currency, the only account allowed to
  go negative.

The invariants are enforced in layers:

| Layer | Mechanism |
| --- | --- |
| Domain | `JournalEntry.create` rejects entries that don't sum to 0, mix currencies or contain zero amounts |
| Database | deferred constraint trigger checks the sum per entry at commit; composite FK (account, currency); `CHECK (balance >= 0)` for user accounts |
| Permissions | the app role has no UPDATE/DELETE on `postings` and `journal_entries`; a trigger blocks the owner role too |
| Verification | `ReconciliationService`: balance = sum of postings per account, and every currency sums to 0 |

## Alternatives considered

- **Balance column only**: simplest, but no audit trail and no way to detect corruption.
- **Event sourcing**: the ledger already is an append-only log of facts; full event sourcing adds
  projections and replay machinery without solving a problem this API has.

## Consequences

- Reconciliation reported **0 discrepancies** after 2,000 concurrent transfers in tests and after
  every load test (~150k transfers per run, `docs/performance.md`).
- A property-based test (jqwik) runs hundreds of random deposit/transfer sequences against the real
  services; deliberately breaking `TransferService` was caught and shrunk to a 1-cent example.
- Two writes per transfer (two postings plus two balance updates) instead of one.
