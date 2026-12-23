# Deploy

Production runs on free tiers that don't ask for a credit card: **Render** (API, Docker),
**Neon** (Postgres 16) and **Upstash** (Redis with TLS), all in US East. Metrics go to **Grafana
Cloud**. Every push to `main` that passes CI triggers a deploy from the `deploy` job in
`.github/workflows/ci.yml`.

```mermaid
flowchart LR
  push[push to main] --> ci[CI: ./mvnw verify]
  ci -->|deploy hook| render[Render builds the image]
  render --> start["container: migrate (Flyway, owner role)<br/>then start the API"]
  start -->|"/health UP"| live[new version live]
  start -->|migration or startup fails| keep[previous version keeps running]
  live -.->|OTLP push| grafana[Grafana Cloud]
```

## How it works

| Concern | Where |
| --- | --- |
| Image | `Dockerfile` (multi-stage, non-root). Entrypoint: no args → API, `migrate` → Flyway only |
| Migrations | Render's free plan has no pre-deploy step, so `RUN_MIGRATIONS_ON_START=true` runs `MigrateMain` (owner role) before the API starts. If it fails, the container never becomes healthy and Render keeps the previous version |
| App database user | `ledger_app`, created by migration V6; no UPDATE/DELETE on the ledger or the audit log |
| Secrets | Render environment variables (`sync: false` in `render.yaml`); nothing in the repo or the image |
| HTTPS | Render terminates TLS; `server.forward-headers-strategy` lets the app see HTTPS (HSTS) |
| Client IP | Render sits behind Cloudflare. The app reads `CF-Connecting-IP` (`SERVER_TOMCAT_REMOTEIP_REMOTE_IP_HEADER`), which Cloudflare sets on every request and rejects with 403 when a client sends its own. `X-Forwarded-For` keeps client-supplied values, so using it would let anyone fake their IP; without the setting, the app saw a different Cloudflare edge IP per request and the per-IP login limit didn't work |
| Health | `GET /health` (public), used by Render's health check |
| Metrics | pushed every 30 s to Grafana Cloud over OTLP; `/actuator/prometheus` stays on internal port 9091 |
| Logs | JSON (ECS) with `requestId` on every line, in the Render dashboard |
| Deploys | `autoDeploy: false`: only CI triggers deploys, after the tests pass |

## Free tier limits

- **Render**: 512 MB RAM and 0.1 CPU. The service sleeps after 15 minutes without traffic, and the
  first request after that takes about a minute (container start + JVM). The JVM runs with
  `-XX:TieredStopAtLevel=1` to start faster on that CPU, at the cost of peak throughput. The load
  test numbers in `docs/performance.md` come from a 2-CPU container, not from this instance.
- **Neon / Upstash**: the free plans are enough for the demo. Never add a payment method to Upstash:
  it moves all free databases to the paid plan.

## First-time setup

These steps need your accounts. If any signup asks for a credit card, stop: the plan assumes none.

1. **Neon** (<https://neon.com>): create a project in **AWS US East 1 (N. Virginia)**, Postgres 16.
   Copy the host, database name, and the owner role and password (`neondb_owner`; it has
   `CREATEROLE`, which migration V6 needs to create `ledger_app`).
2. **Upstash** (<https://upstash.com>): create a Redis database in **us-east-1** with TLS. Copy the
   endpoint and password.
3. **Production secrets**: fresh keys (not the dev ones), written to `.env.render` (git-ignored,
   readable only by you).
   ```bash
   NEON_HOST=... NEON_DB=neondb NEON_OWNER_USER=neondb_owner NEON_OWNER_PASSWORD=... \
   UPSTASH_HOST=... UPSTASH_PASSWORD=... \
   ./scripts/generate-prod-secrets.sh
   ```
4. **Render** (<https://render.com>, sign up with GitHub): *New → Blueprint*, pick this repository.
   Render reads `render.yaml` and asks for the `sync: false` values: paste them from `.env.render`.
   Set `OTLP_METRICS_ENABLED=false` and `none` for the other two `OTLP_*` (don't leave them empty).
   If Render answers "You don't have permission to deploy Blueprints in this workspace", retrying
   worked for us; otherwise create a *Web Service* by hand with the same settings (Docker, branch
   `main`, region Virginia, Free, health check `/health`, auto-deploy off) and the variables from
   `render.yaml` plus `.env.render` (*Add from .env*). Wait for the first deploy, then:
   ```bash
   rm .env.render
   curl https://sebastianleon-ledger-api.onrender.com/health   # the first request after idle can take ~1 min
   open https://sebastianleon-ledger-api.onrender.com/swagger-ui.html
   ```
   If the name is taken, Render adds a suffix to the URL: update it in `README.md` and `docs/api.http`.
5. **Continuous deployment**: in Render, *Settings → Deploy Hook*, copy the URL (it is a secret), then:
   ```bash
   gh secret set RENDER_DEPLOY_HOOK_URL   # paste the URL when asked
   ```
   Until this secret exists, the `deploy` job skips itself with a notice instead of failing.
6. **Metrics (optional)**: create a free Grafana Cloud account and stack in a US East region
   (<https://grafana.com>). In *Connections → OpenTelemetry (OTLP)* click *Generate now* for a
   token; the page shows `OTEL_EXPORTER_OTLP_ENDPOINT` and `OTEL_EXPORTER_OTLP_HEADERS`. In Render set:
   - `OTLP_METRICS_ENABLED=true`
   - `OTLP_METRICS_URL=<OTEL_EXPORTER_OTLP_ENDPOINT>/v1/metrics`
     (e.g. `https://otlp-gateway-prod-us-east-0.grafana.net/otlp/v1/metrics`)
   - `OTLP_AUTHORIZATION=Basic <base64>`: the part of `OTEL_EXPORTER_OTLP_HEADERS` after
     `Authorization=`, with `%20` replaced by a normal space. It is `base64("<instanceId>:<token>")`.

   Then import the dashboard: *Dashboards → New → Import*, upload
   [`docs/grafana/ledger-api-dashboard.json`](grafana/ledger-api-dashboard.json) and pick the
   stack's Prometheus data source (`grafanacloud-…-prom`). Panels: transfers/s, rejected transfers by
   reason, transfer p50/p95/p99, HTTP p95 per endpoint, requests by status, 5xx rate, JVM heap and
   HikariCP connections. Metrics arrive every 30 s; panels fill in after a few minutes of traffic.

## Operations

| Task | How |
| --- | --- |
| Logs | Render dashboard → *Logs* (JSON, search by `requestId`) |
| Restrict browser origins | set `CORS_ALLOWED_ORIGINS=https://my-frontend.example` in Render |
| Rotate keys | rerun `scripts/generate-prod-secrets.sh` and update the variables (invalidates sessions and api_client secrets) |
| Roll back | Render dashboard → *Events* → redeploy a previous deploy (migrations are forward-only) |

The owner database credentials are environment variables of the same service because migrations
run in the container; the API itself connects only as `ledger_app`.
