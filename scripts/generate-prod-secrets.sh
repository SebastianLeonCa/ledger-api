#!/usr/bin/env bash
# Genera los secretos de PRODUCCIÓN (claves nuevas, no las de desarrollo) en .env.render, para
# pegarlos en Render ("Add from .env"). Después de cargarlos, borra el archivo.
#
#   NEON_HOST=ep-xxx.us-east-1.aws.neon.tech NEON_DB=neondb \
#   NEON_OWNER_USER=neondb_owner NEON_OWNER_PASSWORD=... \
#   UPSTASH_HOST=xxx.upstash.io UPSTASH_PASSWORD=... \
#   ./scripts/generate-prod-secrets.sh
#
# Volver a correrlo ROTA las claves JWT y AES: invalida sesiones y secretos de api_clients.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${NEON_HOST:?}" "${NEON_DB:?}" "${NEON_OWNER_USER:?}" "${NEON_OWNER_PASSWORD:?}"
: "${UPSTASH_HOST:?}" "${UPSTASH_PASSWORD:?}"

out=.env.render
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$tmp/private.pem" 2>/dev/null
openssl pkey -in "$tmp/private.pem" -pubout -out "$tmp/public.pem"
one_line() { awk '{ printf "%s\\n", $0 }' "$1"; } # PEM con "\n" literales: la app los convierte

umask 077
cat >"$out" <<VARS
DB_URL=jdbc:postgresql://${NEON_HOST}/${NEON_DB}?sslmode=require
DB_OWNER_USERNAME=${NEON_OWNER_USER}
DB_OWNER_PASSWORD=${NEON_OWNER_PASSWORD}
DB_APP_PASSWORD=$(openssl rand -hex 24)
REDIS_HOST=${UPSTASH_HOST}
REDIS_PASSWORD=${UPSTASH_PASSWORD}
JWT_PRIVATE_KEY=$(one_line "$tmp/private.pem")
JWT_PUBLIC_KEY=$(one_line "$tmp/public.pem")
HMAC_SECRET_ENCRYPTION_KEY=$(openssl rand -base64 32)
VARS
echo "Secretos escritos en $out (solo tú puedes leerlo). Pégalos en Render y luego: rm $out"
