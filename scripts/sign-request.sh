#!/usr/bin/env bash
# Envía un request firmado con HMAC-SHA256 usando curl.
#
# Uso:
#   KEY_ID=ak_... SECRET=... ./scripts/sign-request.sh METHOD PATH[?QUERY] [BODY] [args extra de curl]
#   (BODY es opcional; los args de curl empiezan con "-")
#
# Ejemplos:
#   ./scripts/sign-request.sh GET /api/v1/accounts
#   ./scripts/sign-request.sh POST /api/v1/transfers '{"fromAccountId":"...","toAccountId":"...","amount":100,"currency":"PEN"}' \
#       -H "Idempotency-Key: $(uuidgen)"
#
# Request canónico (debe coincidir byte por byte con CanonicalRequest.java):
#   METHOD\nPATH\nQUERY\nTIMESTAMP\nNONCE\nSHA256_HEX(body)
set -euo pipefail

: "${KEY_ID:?Define KEY_ID}"
: "${SECRET:?Define SECRET}"
BASE_URL="${BASE_URL:-http://localhost:8080}"

if [[ $# -lt 2 ]]; then
  echo "Uso: $0 METHOD PATH [BODY] [args de curl]" >&2
  exit 2
fi
method=$(printf '%s' "$1" | tr '[:lower:]' '[:upper:]')
target=$2
shift 2
# El tercer argumento es el BODY solo si no parece una opción de curl (-H, -w, -o...).
body=""
if [[ $# -gt 0 && "$1" != -* ]]; then
  body=$1
  shift
fi

path=${target%%\?*}
query=""
if [[ "$target" == *\?* ]]; then
  query=${target#*\?}
fi

timestamp=$(date +%s)
nonce=$(openssl rand -hex 16)
body_hash=$(printf '%s' "$body" | openssl dgst -sha256 -hex | awk '{ print $NF }')
canonical=$(printf '%s\n%s\n%s\n%s\n%s\n%s' "$method" "$path" "$query" "$timestamp" "$nonce" "$body_hash")
signature=$(printf '%s' "$canonical" | openssl dgst -sha256 -hmac "$SECRET" -binary | openssl base64 -A)

args=(-sS -X "$method" "$BASE_URL$target"
  -H "X-Key-Id: $KEY_ID"
  -H "X-Timestamp: $timestamp"
  -H "X-Nonce: $nonce"
  -H "X-Signature: $signature")
if [[ -n "$body" ]]; then
  # --data-binary envía el body exacto (-d quitaría saltos de línea y cambiaría el hash).
  args+=(-H "Content-Type: application/json" --data-binary "$body")
fi
curl "${args[@]}" "$@"
