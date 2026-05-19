#!/usr/bin/env bash
set -euo pipefail

MODE="${MODE:-baseline}" # baseline | android
BASE_URL="${BASE_URL:-http://10.0.2.2:9000}"
CLIENT_ID="${CLIENT_ID:-android-demo-client}"
CLIENT_SECRET="${CLIENT_SECRET:-}"
USERNAME="${USERNAME:-demo}"
PASSWORD="${PASSWORD:-demo123}"
AUTH_PATH="${AUTH_PATH:-/oidc/authorize}"
TOKEN_PATH="${TOKEN_PATH:-/oidc/token}"
CURL_TIMEOUT="${CURL_TIMEOUT:-20}"
CONNECT_TIMEOUT="${CONNECT_TIMEOUT:-5}"
CONNECT_TO_FROM="${CONNECT_TO_FROM:-10.0.2.2:9000}"
CONNECT_TO_TO="${CONNECT_TO_TO:-localhost:9000}"

if [[ "$MODE" == "android" ]]; then
  REDIRECT_URI="${REDIRECT_URI:-com.example.devicetrust://oauth2redirect}"
  SCOPE="${SCOPE:-openid profile offline_access}"
  USE_PKCE="${USE_PKCE:-true}"
else
  REDIRECT_URI="${REDIRECT_URI:-http://10.0.2.2:9000/smoke/callback}"
  SCOPE="${SCOPE:-openid profile}"
  USE_PKCE="${USE_PKCE:-true}"
fi

WORK_DIR="$(mktemp -d)"
COOKIE_JAR="$WORK_DIR/cookies.txt"
LOGIN_PAGE="$WORK_DIR/login.html"

cleanup() {
  rm -rf "$WORK_DIR"
}
trap cleanup EXIT

log() {
  printf '\n[%s] %s\n' "$(date '+%H:%M:%S')" "$*"
}

fail() {
  echo "ERROR: $*" >&2
  exit 1
}

urlenc() {
  python3 -c 'import sys, urllib.parse; print(urllib.parse.quote(sys.argv[1], safe=""))' "$1"
}

json_get() {
  python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get(sys.argv[2], ""))' "$1" "$2"
}

dump_cookie_jar() {
  if [[ ! -s "$COOKIE_JAR" ]]; then
    echo "<empty cookie jar>"
    return
  fi
  awk '
    /^#/ { next }
    NF >= 7 {
      printf "cookie domain=%s path=%s secure=%s name=%s\n", $1, $3, $4, $6
    }
  ' "$COOKIE_JAR"
}

header_value() {
  local file="$1"
  local key="$2"
  awk -v k="$(echo "$key" | tr '[:upper:]' '[:lower:]')" 'tolower($1)==k":" {v=$2} END{gsub("\r", "", v); print v}' "$file"
}

http_status() {
  local file="$1"
  awk 'toupper($1)=="HTTP/1.1" || toupper($1)=="HTTP/2" || toupper($1)=="HTTP/1.0" {code=$2} END {print code}' "$file"
}

curl_connect_args() {
  if [[ -n "$CONNECT_TO_FROM" && -n "$CONNECT_TO_TO" ]]; then
    printf '%s\n' --connect-to "$CONNECT_TO_FROM:$CONNECT_TO_TO"
  fi
}

gen_pkce() {
  PKCE_VERIFIER="$(python3 - <<'PY'
import secrets,string
alphabet = string.ascii_letters + string.digits + '-._~'
print(''.join(secrets.choice(alphabet) for _ in range(64)))
PY
)"
  PKCE_CHALLENGE="$(python3 - <<PY
import hashlib,base64
verifier = """$PKCE_VERIFIER""".encode()
digest = hashlib.sha256(verifier).digest()
print(base64.urlsafe_b64encode(digest).rstrip(b'=').decode())
PY
)"
}

STATE="smoke-state-$(date +%s)"
NONCE="smoke-nonce-$(date +%s)"

if [[ "$USE_PKCE" == "true" ]]; then
  gen_pkce
fi

AUTH_URL="$BASE_URL$AUTH_PATH?client_id=$(urlenc "$CLIENT_ID")&redirect_uri=$(urlenc "$REDIRECT_URI")&response_type=code&scope=$(urlenc "$SCOPE")&state=$(urlenc "$STATE")&nonce=$(urlenc "$NONCE")"
if [[ "$USE_PKCE" == "true" ]]; then
  AUTH_URL="$AUTH_URL&code_challenge_method=S256&code_challenge=$(urlenc "$PKCE_CHALLENGE")"
fi

log "1. Open authorize endpoint and follow to CAS login page"
echo "MODE=$MODE"
echo "AUTH_URL=$AUTH_URL"
echo "curl --connect-to: $CONNECT_TO_FROM -> $CONNECT_TO_TO"

CURRENT_URL="$AUTH_URL"
LOGIN_URL=""
for i in 1 2 3 4 5; do
  HEADERS="$WORK_DIR/auth-$i.headers"
  BODY="$WORK_DIR/auth-$i.body"
  echo "GET $CURRENT_URL"
  curl -sS -k $(curl_connect_args) --connect-timeout "$CONNECT_TIMEOUT" --max-time "$CURL_TIMEOUT" \
    -c "$COOKIE_JAR" -b "$COOKIE_JAR" -D "$HEADERS" -o "$BODY" "$CURRENT_URL" || true

  STATUS="$(http_status "$HEADERS")"
  NEXT_LOCATION="$(header_value "$HEADERS" "Location")"
  echo "HTTP ${STATUS:-unknown} Location: ${NEXT_LOCATION:-<none>}"

  if grep -q 'name="execution"' "$BODY"; then
    cp "$BODY" "$LOGIN_PAGE"
    LOGIN_URL="$CURRENT_URL"
    break
  fi

  [[ -n "$NEXT_LOCATION" ]] || break
  if [[ "$NEXT_LOCATION" == /* ]]; then
    CURRENT_URL="$BASE_URL$NEXT_LOCATION"
  else
    CURRENT_URL="$NEXT_LOCATION"
  fi
done

[[ -s "$LOGIN_PAGE" ]] || fail "Login page not downloaded; authorize did not reach /login"
echo "Login page URL: $LOGIN_URL"

EXECUTION="$(grep -o 'name="execution" value="[^"]*"' "$LOGIN_PAGE" | sed -E 's/.*value="([^"]*)".*/\1/' | head -1 || true)"
[[ -n "$EXECUTION" ]] || fail "Could not find CAS execution token"

action_url="$(grep -o '<form[^>]*id="fm1"[^>]*action="[^"]*"' "$LOGIN_PAGE" | sed -E 's/.*action="([^"]*)".*/\1/' | head -1 || true)"
if [[ -n "$action_url" && "$action_url" == /* ]]; then
  LOGIN_POST_URL="$BASE_URL$action_url"
else
  LOGIN_POST_URL="$BASE_URL/login"
fi

log "2. Submit CAS login form"
echo "POST $LOGIN_POST_URL"
LOGIN_HEADERS="$WORK_DIR/login-headers.txt"
curl -sS -k $(curl_connect_args) --connect-timeout "$CONNECT_TIMEOUT" --max-time "$CURL_TIMEOUT" \
  -c "$COOKIE_JAR" -b "$COOKIE_JAR" -D "$LOGIN_HEADERS" -o /dev/null \
  -X POST "$LOGIN_POST_URL" \
  --data-urlencode "username=$USERNAME" \
  --data-urlencode "password=$PASSWORD" \
  --data-urlencode "execution=$EXECUTION" \
  --data-urlencode "_eventId=submit" \
  --data-urlencode "geolocation=" || true

CALLBACK_URL="$(header_value "$LOGIN_HEADERS" "Location")"
echo "Login Location: ${CALLBACK_URL:-<none>}"
[[ -n "$CALLBACK_URL" ]] || fail "CAS login did not return redirect Location"
echo "Cookie jar after login:"
dump_cookie_jar

log "3. Follow callback redirects and capture authorization code"
CURRENT_URL="$CALLBACK_URL"
FINAL_LOCATION=""
for i in 1 2 3 4 5; do
  HEADERS="$WORK_DIR/follow-$i.headers"
  BODY="$WORK_DIR/follow-$i.body"
  curl -sS -k $(curl_connect_args) --connect-timeout "$CONNECT_TIMEOUT" --max-time "$CURL_TIMEOUT" \
    -c "$COOKIE_JAR" -b "$COOKIE_JAR" -D "$HEADERS" -o "$BODY" "$CURRENT_URL" || true

  STATUS="$(http_status "$HEADERS")"
  NEXT_LOCATION="$(header_value "$HEADERS" "Location")"
  echo "Redirect $i: HTTP ${STATUS:-unknown} Location: ${NEXT_LOCATION:-<none>}"

  if [[ -z "$NEXT_LOCATION" ]]; then
    echo "No redirect body preview:"
    python3 - <<PY2 "$BODY"
from pathlib import Path
import re, sys
p = Path(sys.argv[1])
text = p.read_text(errors='ignore') if p.exists() else ''
text = re.sub(r'<script[\s\S]*?</script>', '', text, flags=re.I)
text = re.sub(r'<style[\s\S]*?</style>', '', text, flags=re.I)
text = re.sub(r'<[^>]+>', ' ', text)
text = re.sub(r'\s+', ' ', text).strip()
print(text[:1200] if text else '<empty>')
PY2
    break
  fi

  FINAL_LOCATION="$NEXT_LOCATION"
  if [[ "$NEXT_LOCATION" == "$REDIRECT_URI"* ]]; then
    break
  fi

  if [[ "$NEXT_LOCATION" == /* ]]; then
    CURRENT_URL="$BASE_URL$NEXT_LOCATION"
  else
    CURRENT_URL="$NEXT_LOCATION"
  fi
done

echo "FINAL_LOCATION=${FINAL_LOCATION:-<none>}"
[[ "$FINAL_LOCATION" == "$REDIRECT_URI"* ]] || fail "Final redirect is not redirect_uri"

CODE="$(python3 - <<PY
from urllib.parse import urlparse, parse_qs
u = urlparse('$FINAL_LOCATION')
print(parse_qs(u.query).get('code', [''])[0])
PY
)"
RETURNED_STATE="$(python3 - <<PY
from urllib.parse import urlparse, parse_qs
u = urlparse('$FINAL_LOCATION')
print(parse_qs(u.query).get('state', [''])[0])
PY
)"

[[ -n "$CODE" ]] || fail "No authorization code in final redirect"
[[ "$RETURNED_STATE" == "$STATE" ]] || fail "State mismatch: expected=$STATE actual=$RETURNED_STATE"

echo "Authorization code: $CODE"

log "4. Exchange authorization code for tokens"
TOKEN_JSON="$WORK_DIR/token.json"
TOKEN_ARGS=(
  --data-urlencode "grant_type=authorization_code"
  --data-urlencode "client_id=$CLIENT_ID"
  --data-urlencode "redirect_uri=$REDIRECT_URI"
  --data-urlencode "code=$CODE"
)
if [[ -n "$CLIENT_SECRET" ]]; then
  TOKEN_ARGS+=(--data-urlencode "client_secret=$CLIENT_SECRET")
fi
if [[ "$USE_PKCE" == "true" ]]; then
  TOKEN_ARGS+=(--data-urlencode "code_verifier=$PKCE_VERIFIER")
fi

curl -sS -k $(curl_connect_args) --connect-timeout "$CONNECT_TIMEOUT" --max-time "$CURL_TIMEOUT" \
  -X POST "$BASE_URL$TOKEN_PATH" \
  -H 'Content-Type: application/x-www-form-urlencoded' \
  "${TOKEN_ARGS[@]}" \
  -o "$TOKEN_JSON"

cat "$TOKEN_JSON"
echo

ACCESS_TOKEN="$(json_get "$TOKEN_JSON" access_token)"
ID_TOKEN="$(json_get "$TOKEN_JSON" id_token)"
REFRESH_TOKEN="$(json_get "$TOKEN_JSON" refresh_token)"
[[ -n "$ACCESS_TOKEN" ]] || fail "No access_token returned"
[[ -n "$ID_TOKEN" ]] || fail "No id_token returned"

if [[ "$MODE" == "android" ]]; then
  [[ -n "$REFRESH_TOKEN" ]] || fail "No refresh_token returned in android mode"
fi

if [[ "$ACCESS_TOKEN" == AT-* ]]; then
  echo "Access token format: opaque (CAS AT-*)"
else
  echo "Access token format: non-opaque"
fi

log "Smoke flow completed: OIDC $MODE works"
