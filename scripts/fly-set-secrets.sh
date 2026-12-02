#!/usr/bin/env bash
# Carga los secretos de producción en Fly. Genera claves NUEVAS (no las de desarrollo) y no las
# deja en disco. Necesita `fly auth login` y estas variables con los datos de Neon y Upstash:
#
#   NEON_HOST=ep-xxx.sa-east-1.aws.neon.tech NEON_DB=neondb \
#   NEON_OWNER_USER=neondb_owner NEON_OWNER_PASSWORD=... \
#   UPSTASH_HOST=xxx.upstash.io UPSTASH_PASSWORD=... \
#   ./scripts/fly-set-secrets.sh
#
# Volver a correrlo ROTA las claves JWT y AES: invalida las sesiones y los secretos de api_clients.
set -euo pipefail
: "${NEON_HOST:?}" "${NEON_DB:?}" "${NEON_OWNER_USER:?}" "${NEON_OWNER_PASSWORD:?}"
: "${UPSTASH_HOST:?}" "${UPSTASH_PASSWORD:?}"
APP=${FLY_APP:-sebastianleon-ledger-api}

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$tmp/private.pem" 2>/dev/null
openssl pkey -in "$tmp/private.pem" -pubout -out "$tmp/public.pem"

# Contraseña del rol de la app: la migración V6 crea el rol con ella (sin comillas simples).
app_db_password=$(openssl rand -hex 24)

fly secrets set --app "$APP" --stage \
  DB_URL="jdbc:postgresql://${NEON_HOST}/${NEON_DB}?sslmode=require" \
  DB_OWNER_USERNAME="$NEON_OWNER_USER" \
  DB_OWNER_PASSWORD="$NEON_OWNER_PASSWORD" \
  DB_APP_USERNAME="ledger_app" \
  DB_APP_PASSWORD="$app_db_password" \
  REDIS_HOST="$UPSTASH_HOST" \
  REDIS_PORT="6379" \
  REDIS_PASSWORD="$UPSTASH_PASSWORD" \
  REDIS_SSL="true" \
  JWT_PRIVATE_KEY="$(cat "$tmp/private.pem")" \
  JWT_PUBLIC_KEY="$(cat "$tmp/public.pem")" \
  HMAC_SECRET_ENCRYPTION_KEY="$(openssl rand -base64 32)"

echo "Secretos cargados en $APP (staged). Se aplican en el próximo 'fly deploy'."
