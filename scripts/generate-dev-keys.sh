#!/usr/bin/env bash
# Genera las claves de desarrollo local en .env (ignorado por git). Idempotente: no pisa
# valores que ya existan. Uso: ./scripts/generate-dev-keys.sh
set -euo pipefail
cd "$(dirname "$0")/.."

[[ -f .env ]] || cp .env.example .env

if grep -qE '^HMAC_SECRET_ENCRYPTION_KEY=.+' .env; then
  echo "HMAC_SECRET_ENCRYPTION_KEY ya existe en .env; no se cambia."
else
  key=$(openssl rand -base64 32)
  if grep -q '^HMAC_SECRET_ENCRYPTION_KEY=' .env; then
    tmp=$(mktemp)
    awk -v k="$key" '/^HMAC_SECRET_ENCRYPTION_KEY=/ { print "HMAC_SECRET_ENCRYPTION_KEY=" k; next } { print }' .env >"$tmp"
    mv "$tmp" .env
  else
    printf '\nHMAC_SECRET_ENCRYPTION_KEY=%s\n' "$key" >>.env
  fi
  echo "HMAC_SECRET_ENCRYPTION_KEY generada en .env."
fi
chmod 600 .env
