#!/usr/bin/env sh
# Starts the web image as production does, with throwaway sign-in settings and no backend, and checks that
# the standalone server answers: the sign-in page, the tracker script at /om.js and the latest release at
# /s/om.<hash>.js (packages/tracker/releases/latest.json), and the redirect of a
# signed-out visitor from a dashboard page to sign-in.
# Usage: apps/web/scripts/smoke-test-image.sh [image]
set -eu

image="${1:-openmetrics-web}"
name="openmetrics-web-smoke-$$"
port="${SMOKE_PORT:-13000}"
origin="http://127.0.0.1:$port"
release="$(sed -n 's/.*"file": "\(om\.[0-9a-f]*\.js\)".*/\1/p' "$(dirname "$0")/../../../packages/tracker/releases/latest.json")"

cleanup() { docker rm -f "$name" >/dev/null 2>&1 || true; }
trap cleanup EXIT

docker run -d --name "$name" -p "127.0.0.1:$port:3000" \
  -e AUTH_URL="$origin" \
  -e AUTH_SECRET=smoke-test-secret-not-used-anywhere-else \
  -e AUTH_ZITADEL_ISSUER=http://127.0.0.1:9 \
  -e AUTH_ZITADEL_ID=smoke-test \
  -e AUTH_ZITADEL_SECRET=smoke-test \
  -e BACKEND_URL=http://127.0.0.1:9 \
  "$image" >/dev/null

check() {
  # $1: path, $2: expected status, $3: text the body or the Location header must contain
  response=$(curl -sS -o /dev/null -w '%{http_code} %{redirect_url}' "$origin$1" 2>/dev/null) || return 1
  body=$(curl -sS "$origin$1" 2>/dev/null) || return 1
  [ "${response%% *}" = "$2" ] || return 1
  case "$body ${response#* }" in *"$3"*) return 0 ;; esac
  return 1
}

for _ in $(seq 1 60); do
  if check /login 200 "<html" 2>/dev/null; then
    check /om.js 200 "/t/v1/events" || { echo "/om.js is not the tracker script" >&2; docker logs "$name" >&2; exit 1; }
    check "/s/$release" 200 "/t/v1/events" || { echo "/s/$release, the latest release, is not served" >&2; docker logs "$name" >&2; exit 1; }
    check /websites 307 "/login" || { echo "/websites does not send a signed-out visitor to /login" >&2; docker logs "$name" >&2; exit 1; }
    # The image's HEALTHCHECK: the first check runs 10 seconds after the start.
    for _ in $(seq 1 60); do
      if [ "$(docker inspect --format '{{.State.Health.Status}}' "$name")" = healthy ]; then
        echo "Sign-in page: 200; tracker script and latest release: 200; signed-out /websites: redirected to /login; health: healthy"
        exit 0
      fi
      sleep 1
    done
    echo "The container did not report healthy within 60 seconds." >&2
    docker logs "$name" >&2
    exit 1
  fi
  sleep 1
done

echo "The web server did not answer /login within 60 seconds." >&2
docker logs "$name" >&2
exit 1
