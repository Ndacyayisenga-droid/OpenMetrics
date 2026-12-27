#!/bin/sh
# Starts the documentation image and checks what readers get: the pages, the 404 page, the security headers, and no
# request to another site (no web fonts from Google). Usage: docs-site/smoke-test.sh <image> [port]
set -eu
image="${1:?usage: smoke-test.sh <image> [port]}"
port="${2:-8099}"
name="openmetrics-docs-smoke-$$"
base="http://127.0.0.1:$port"

docker run -d --rm --name "$name" -p "127.0.0.1:$port:8080" "$image" > /dev/null
trap 'docker rm -f "$name" > /dev/null 2>&1 || true' EXIT

for _ in $(seq 1 30); do
  curl -fsS -o /dev/null "$base/healthz" 2>/dev/null && break
  sleep 1
done

fail() { echo "FAIL: $*"; docker logs "$name" 2>&1 | tail -20; exit 1; }

status() { curl -s -o /dev/null -w '%{http_code}' "$base$1"; }

for path in / /get-started/quick-start/ /integrate/frameworks/ /track/custom-events/ /developers/stats-api/ /developers/api-reference/ /privacy/ \
  /problems/ /search.json /assets/logo.svg /assets/dashboard.svg; do
  [ "$(status "$path")" = 200 ] || fail "$path is not 200"
done
[ "$(status /no-such-page/)" = 404 ] || fail "a missing page is not 404"
curl -fsS "$base/" | grep -q "Open Metrics" || fail "the home page has no title"
curl -s "$base/no-such-page/" | grep -qi "404" || fail "the 404 page is not served"

# The problem details "type" of an API error opens the code's section of the error-code page.
for code in validation_failed unknown_member events_rejected; do
  location=$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' "$base/problems/$code")
  [ "$location" = "301 $base/problems/#$code" ] || fail "/problems/$code answers $location"
  curl -fsS "$base/problems/" | grep -q "id=\"$code\"" || fail "the error-code page has no section $code"
done

headers=$(curl -fsSI "$base/")
for header in content-security-policy strict-transport-security x-content-type-options x-frame-options referrer-policy; do
  echo "$headers" | grep -qi "^$header:" || fail "header $header is missing"
done
echo "$headers" | grep -qi "^server:" && fail "the Server header is sent"

curl -fsS "$base/" | grep -q "fonts.googleapis.com" && fail "the page loads Google Fonts"

echo "docs image OK: pages, 404, error-code links, security headers, no external fonts"
