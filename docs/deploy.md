# Deploy

Production runs on **Fly.io** (API), **Neon** (Postgres 16) and **Upstash** (Redis with TLS), all in
São Paulo. Every push to `main` that passes CI is deployed by the `deploy` job in
`.github/workflows/ci.yml`.

```mermaid
flowchart LR
  dev[push to main] --> ci[CI: ./mvnw verify]
  ci --> deploy[flyctl deploy]
  deploy --> release["release_command: migrate<br/>(Flyway, owner role)"]
  release -->|ok| rolling[rolling update of the API]
  release -->|fails| keep[previous version keeps running]
```

## How it works

| Concern | Where |
| --- | --- |
| Image | `Dockerfile` (multi-stage, non-root). Entrypoint: no args → API, `migrate` → Flyway only |
| Migrations | `fly.toml` → `release_command = "migrate"` runs `MigrateMain` with the **owner** role before the new version starts |
| App database user | `ledger_app`, created by migration V6; no UPDATE/DELETE on the ledger or the audit log |
| Secrets | Fly secrets only (`scripts/fly-set-secrets.sh`); nothing in the repo or the image |
| HTTPS | Fly terminates TLS (`force_https`); `server.forward-headers-strategy` lets the app see HTTPS (HSTS) and the client IP (rate limits) |
| Health | `GET /health` (public), used by Fly health checks |
| Metrics | `/actuator/prometheus` on internal port 9091, scraped by Fly's managed Prometheus; not exposed publicly |
| Logs | JSON (ECS) with `requestId` on every line: `fly logs` |

## First-time setup

These steps need your accounts, so they are not automated.

1. **Fly.io**: install the CLI and log in.
   ```bash
   brew install flyctl
   fly auth login
   fly apps create sebastianleon-ledger-api   # if taken, change `app` in fly.toml
   ```
2. **Neon**: create a project in region *AWS São Paulo (sa-east-1)*, Postgres 16. Copy the host,
   database name, and the owner role and password (`neondb_owner`; it has `CREATEROLE`, which
   migration V6 needs to create `ledger_app`).
3. **Upstash**: create a Redis database in *sa-east-1* with TLS enabled. Copy the endpoint and password.
4. **Secrets**: generates fresh production keys (not the dev ones) without writing them to disk.
   ```bash
   NEON_HOST=... NEON_DB=neondb NEON_OWNER_USER=neondb_owner NEON_OWNER_PASSWORD=... \
   UPSTASH_HOST=... UPSTASH_PASSWORD=... \
   ./scripts/fly-set-secrets.sh
   ```
5. **First deploy** (runs the migrations, then starts the API):
   ```bash
   fly deploy
   curl https://sebastianleon-ledger-api.fly.dev/health
   open https://sebastianleon-ledger-api.fly.dev/swagger-ui.html
   ```
6. **Continuous deployment**: give GitHub a deploy-only token.
   ```bash
   fly tokens create deploy --app sebastianleon-ledger-api -x 8760h | gh secret set FLY_API_TOKEN
   ```
   Until this secret exists, the `deploy` job skips itself with a notice instead of failing.
7. **Dashboard**: open *Metrics* in the Fly dashboard (Grafana at fly-metrics.net). Useful queries:
   - Throughput: `sum(rate(transfers_total{app="sebastianleon-ledger-api"}[5m]))`
   - Failures by reason: `sum by (reason) (rate(transfers_failed_total[5m]))`
   - Latency p95: `histogram_quantile(0.95, sum by (le) (rate(transfer_duration_seconds_bucket[5m])))`
   - HTTP p95: `histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket[5m])))`

## Operations

| Task | Command |
| --- | --- |
| Logs | `fly logs` |
| Restrict browser origins | `fly secrets set CORS_ALLOWED_ORIGINS=https://my-frontend.example` |
| Rotate keys | rerun `scripts/fly-set-secrets.sh` (invalidates sessions and api_client secrets) |
| Roll back | `fly releases` then `fly deploy --image <previous image>` (migrations are forward-only) |

## Cost and limits

The VM is `shared-cpu-1x` with 512 MB and stops when idle (`auto_stop_machines`), so the first
request after a while takes a few seconds (machine start + JVM). Neon and Upstash free tiers are
enough for the demo. The owner database credentials are Fly secrets visible to every machine of the
app; the API itself connects only as `ledger_app`.
