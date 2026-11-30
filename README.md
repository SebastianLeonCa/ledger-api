# ledger-api

[![CI](https://github.com/SebastianLeonCa/ledger-api/actions/workflows/ci.yml/badge.svg)](https://github.com/SebastianLeonCa/ledger-api/actions/workflows/ci.yml)

REST payments API with a double-entry ledger, built with Java 21, Spring Boot 3, PostgreSQL 16 and Redis 7.

> Work in progress. Features (auth, accounts, transfers, idempotency, HMAC signing, 2FA) are being added incrementally.

## Quickstart

Requirements: Java 21 and Docker.

```bash
cp .env.example .env          # local-only defaults
docker compose up -d          # Postgres 16 + Redis 7
./mvnw spring-boot:run        # starts the API on :8080 (profile: local)
curl localhost:8080/actuator/health
```

## Tests

```bash
./mvnw verify
```

Runs unit tests, integration tests against real Postgres and Redis (Testcontainers), the formatting check (Spotless) and the coverage report (JaCoCo, at `target/site/jacoco/index.html`).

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
