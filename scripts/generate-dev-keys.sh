#!/usr/bin/env bash
# Genera las claves de desarrollo local en .env (ignorado por git). Idempotente: no pisa
# valores que ya existan. Uso: ./scripts/generate-dev-keys.sh
set -euo pipefail
cd "$(dirname "$0")/.."

[[ -f .env ]] || cp .env.example .env

# Escribe VAR=valor en .env (reemplaza la línea vacía o la agrega). ENVIRON evita que awk
# interprete las barras invertidas del valor.
set_var() {
  local name=$1 value=$2
  if grep -q "^${name}=" .env; then
    local tmp
    tmp=$(mktemp)
    NAME="$name" VALUE="$value" awk -F= '$1 == ENVIRON["NAME"] { print ENVIRON["NAME"] "=" ENVIRON["VALUE"]; next } { print }' .env >"$tmp"
    mv "$tmp" .env
  else
    printf '%s=%s\n' "$name" "$value" >>.env
  fi
}

is_set() { grep -qE "^$1=.+" .env; }

if is_set HMAC_SECRET_ENCRYPTION_KEY; then
  echo "HMAC_SECRET_ENCRYPTION_KEY ya existe en .env; no se cambia."
else
  set_var HMAC_SECRET_ENCRYPTION_KEY "$(openssl rand -base64 32)"
  echo "HMAC_SECRET_ENCRYPTION_KEY generada en .env."
fi

if is_set JWT_PRIVATE_KEY && is_set JWT_PUBLIC_KEY; then
  echo "Claves JWT ya existen en .env; no se cambian."
else
  tmpdir=$(mktemp -d)
  trap 'rm -rf "$tmpdir"' EXIT
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$tmpdir/private.pem" 2>/dev/null
  openssl pkey -in "$tmpdir/private.pem" -pubout -out "$tmpdir/public.pem"
  # PEM en una sola línea con "\n" literales: la app los convierte de vuelta (JwtConfig).
  set_var JWT_PRIVATE_KEY "$(awk '{ printf "%s\\n", $0 }' "$tmpdir/private.pem")"
  set_var JWT_PUBLIC_KEY "$(awk '{ printf "%s\\n", $0 }' "$tmpdir/public.pem")"
  echo "Claves JWT (RS256) generadas en .env."
fi
chmod 600 .env
