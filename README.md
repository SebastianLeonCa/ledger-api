# ledger-api

[![CI](https://github.com/SebastianLeonCa/ledger-api/actions/workflows/ci.yml/badge.svg)](https://github.com/SebastianLeonCa/ledger-api/actions/workflows/ci.yml)

REST payments API with a double-entry ledger, built with Java 21, Spring Boot 3, PostgreSQL 16 and Redis 7.

> Work in progress. Features (auth, accounts, transfers, idempotency, HMAC signing, 2FA) are being added incrementally.

## Quickstart

Requirements: Docker and OpenSSL.

```bash
./scripts/generate-dev-keys.sh   # once: creates .env with local-only keys
docker compose up -d --build     # API + Postgres 16 + Redis 7
curl localhost:8080/actuator/health
```

For development with live reload of your changes (requires Java 21):

```bash
docker compose up -d postgres redis
./mvnw spring-boot:run           # profile: local, reads .env
```

## Tests

```bash
./mvnw verify
```

Runs unit tests, property-based tests (jqwik), integration tests against real Postgres and Redis (Testcontainers), the formatting check (Spotless) and the coverage report (JaCoCo, at `target/site/jacoco/index.html`). The build fails if line coverage drops below 80%.

## Performance

~2,500 req/s with transfer p95 of 57 ms, 0 errors and 0 ledger discrepancies under 50 concurrent users. Methodology, results and query analysis: [docs/performance.md](docs/performance.md). Reproduce with `./load-tests/run.sh 10 my-run` (requires k6).

Format the code with `./mvnw spotless:apply`.

## Errors

All errors are returned as `application/problem+json` ([RFC 7807](https://www.rfc-editor.org/rfc/rfc7807)) with a stable `code`:

```json
{
  "type": "https://ledger-api/errors/resource-not-found",
  "title": "Resource not found",
  "status": 404,
  "detail": "Resource not found",
  "code": "RESOURCE_NOT_FOUND"
}
```

## License

[MIT](LICENSE)
