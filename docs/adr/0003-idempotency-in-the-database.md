# 3. Idempotency keys stored in Postgres, committed with the operation

**Status:** accepted

## Context

Mobile clients retry on timeouts. Without idempotency, a retry after a timeout whose request had
actually succeeded charges twice. Every money-moving endpoint requires an `Idempotency-Key`.

## Decision

Table `idempotency_keys` with primary key `(user_id, key)`, a SHA-256 fingerprint of method + path
+ body, a status, and the stored response (JSONB).

1. **Claim** the key in its own short transaction (`INSERT ... ON CONFLICT`), so parallel requests
   see it as taken. The claim has a lease (30 s) and a random `claim_token`.
2. In **one transaction**: lock the own claim (`FOR UPDATE ... WHERE claim_token = ?`), run the
   operation, and store the response. The operation and the "completed" mark commit together.
3. A retry with the same key and body gets the stored response (`Idempotent-Replayed: true`); a
   different body gets 422; a request still in progress gets 409.

Business errors (4xx) are stored and replayed too, like Stripe, except `STEP_UP_REQUIRED`, which
the client fixes by adding a TOTP code on retry.

## Alternatives considered

- **Redis with a TTL**: fast, but the "completed" mark could not commit atomically with the
  transfer: a crash between the two leaves either a transfer without a key (double charge on retry)
  or a key without a transfer.
- **Unique constraint on a client reference in `journal_entries`**: prevents duplicates but cannot
  replay the original response or detect a reused key with a different body.

## Consequences

- `IdempotencyIT` sends 10 parallel requests with the same key, 10 times: **exactly 1 transfer per
  run, 0 duplicate charges** (the rest get the stored 201 or a 409).
- If the process dies mid-operation, the transaction rolls back and the claim's lease expires; a
  later retry takes over safely.
- One extra round trip per money-moving request.
