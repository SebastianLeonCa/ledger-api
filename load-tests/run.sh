#!/usr/bin/env bash
# Corre una prueba de carga completa y reproducible.
#
# Uso: ./load-tests/run.sh <pool-de-hikari> <etiqueta>     p. ej. ./load-tests/run.sh 10 baseline
#
# 1. Reinicia el API (contenedor) con ese pool y rate limits altos: la prueba mide el API, no el
#    rate limiter (que sigue activo, así que su costo en Redis sí se mide).
# 2. Corre k6 (50 VUs, 2 min) y guarda el resumen en load-tests/results/<etiqueta>.json.
# 3. Reconcilia el ledger y comprueba 1 evento de auditoría por cada transferencia de la corrida.
set -euo pipefail
cd "$(dirname "$0")/.."

pool=${1:?pool size}
label=${2:?label}
psql() { docker compose exec -T postgres psql -U ledger -d ledger -qAt "$@" </dev/null; }

DB_POOL_SIZE=$pool RATE_LIMIT_USER_PER_MINUTE=1000000 RATE_LIMIT_LOGIN_PER_MINUTE=1000000 \
  docker compose up -d --wait api >/dev/null
echo "API reiniciado con pool=$pool"

since=$(psql -c "select now()")
k6_status=0
k6 run -q -e LABEL="$label" load-tests/transfers.js || k6_status=$?

echo "== reconciliación"
docker compose exec -T postgres psql -U ledger -d ledger -f - <load-tests/reconcile.sql
transfers=$(psql -c "select count(*) from journal_entries where type = 'TRANSFER' and created_at >= '$since'")
events=$(psql -c "select count(*) from audit_events where action = 'TRANSFER_COMPLETED' and created_at >= '$since'")
echo "transferencias de esta corrida: $transfers | eventos TRANSFER_COMPLETED: $events"
[[ "$transfers" == "$events" ]] && echo "auditoría completa" || { echo "FALTAN EVENTOS DE AUDITORÍA"; exit 1; }
exit "$k6_status" # distinto de 0 si k6 no cumplió algún threshold
