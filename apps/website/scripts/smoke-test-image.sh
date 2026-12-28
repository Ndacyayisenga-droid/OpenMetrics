#!/bin/sh
# Starts the website image and checks what visitors get: every page, the 404 page, the sign-up and docs redirects, the
# security headers and no request to another site. The backend is not reachable, so the pricing and status pages must
# still answer. Usage: apps/website/scripts/smoke-test-image.sh <image> [port]
set -eu
image="${1:?usage: smoke-test-image.sh <image> [port]}"
port="${2:-3299}"
name="openmetrics-website-smoke-$$"
base="http://127.0.0.1:$port"

docker run -d --rm --name "$name" -p "127.0.0.1:$port:3200" \
  -e APP_URL=https://app.example.test -e DOCS_URL=https://docs.example.test \
  -e BACKEND_URL=http://127.0.0.1:9 -e STATUS_ORIGIN=http://127.0.0.1:9 "$image" > /dev/null
trap 'docker rm -f "$name" > /dev/null 2>&1 || true' EXIT

for _ in $(seq 1 30); do
  curl -fsS -o /dev/null "$base/" 2>/dev/null && break
  sleep 1
done

fail() { echo "FAIL: $*"; docker logs "$name" 2>&1 | tail -20; exit 1; }

status() { curl -s -o /dev/null -w '%{http_code}' "$base$1"; }

for path in / /features /pricing /status /imprint /terms /privacy /dpa /subprocessors /robots.txt; do
  [ "$(status "$path")" = 200 ] || fail "$path is not 200"
done
[ "$(status /no-such-page)" = 404 ] || fail "a missing page is not 404"
curl -fsS "$base/" | grep -q "Open Metrics" || fail "the home page has no title"

location=$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' "$base/signup")
[ "$location" = "307 https://app.example.test/login" ] || fail "/signup answers $location"
location=$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' "$base/docs")
[ "$location" = "307 https://docs.example.test/" ] || fail "/docs answers $location"

headers=$(curl -fsSI "$base/")
for header in content-security-policy strict-transport-security x-content-type-options x-frame-options referrer-policy \
  permissions-policy; do
  echo "$headers" | grep -qi "^$header:" || fail "header $header is missing"
done
echo "$headers" | grep -qi "^x-powered-by:" && fail "the X-Powered-By header is sent"

curl -fsS "$base/" | grep -q "fonts.googleapis.com" && fail "the page loads Google Fonts"

echo "website image OK: pages, 404, redirects, security headers, no external fonts"
