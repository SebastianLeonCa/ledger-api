# 4. Modular monolith organized by domain packages

**Status:** accepted

## Context

The API has a handful of domains (auth, accounts, ledger, security, audit) that share one database
and must change together inside single transactions (a transfer writes postings, balances, an
idempotency record and an audit event atomically).

## Decision

One deployable Spring Boot application, organized by domain packages: `auth`, `accounts`,
`ledger`, `security`, `audit`, `common`, `config`. Controllers are thin, logic lives in services,
DTOs are records, and JPA entities never leave their package's services. Repositories are
package-private where possible (`JournalEntryRepository` only exposes `save`).

## Alternatives considered

- **Microservices** (auth, ledger, audit): independent deploys, but cross-service transactions
  would need sagas or an outbox for what is now one ACID transaction, plus network failure modes,
  service discovery and distributed tracing. Not justified at this size.
- **Layered packages** (`controllers/`, `services/`, `repositories/`): common, but scatters each
  feature across the tree and hides domain boundaries.

## Consequences

- Transfers, idempotency and audit commit atomically with plain `@Transactional`.
- One image, one deploy, one place to debug (`X-Request-Id` in every log line).
- Boundaries are by convention, not enforced by the build. Dependencies mostly point one way:
  `ledger` depends on `accounts`, `audit` and `auth` (step-up); `auth` and `accounts` never depend on
  `ledger` (only the `demo` seeder does). That keeps extracting a module later (e.g. audit via a
  transactional outbox) a contained change.
