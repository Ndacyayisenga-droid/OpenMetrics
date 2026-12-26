#!/usr/bin/env sh
# Tests the production Caddyfile against docs/ARCHITECTURE.md section 15.2, with stand-ins for the web app and the
# backend that echo the X-Forwarded-For they receive:
# - HTTPS with HSTS, and HTTP redirects to HTTPS;
# - /t/* goes to the backend, and so do the reads with a secret API key (Stats API, event schemas); everything else
#   goes to the web app;
# - a client cannot choose the address the backend sees: a forged X-Forwarded-For is replaced;
# - no client address, port or header reaches Caddy's logs, also not from failed requests.
# Needs Docker only; uses the Caddy image of deploy/docker-compose.prod.yml. Usage: deploy/caddy/test-privacy.sh
set -eu

here="$(cd "$(dirname "$0")" && pwd)"
image="$(sed -n 's/^ *image: \(caddy:.*\)$/\1/p' "$here/../docker-compose.prod.yml")"
network="openmetrics-caddy-test-$$"
# The Caddyfile with a route to the blue color, as deploy.sh writes it.
config="$(mktemp -d)"
cp "$here/Caddyfile" "$config/"
echo 'import routes blue' > "$config/active.caddy"
port="${TEST_PORT:-18443}"
http_port="${TEST_HTTP_PORT:-18080}"
forged="203.0.113.77"

cleanup() {
  docker rm -f "$network-caddy" "$network-web" "$network-backend" >/dev/null 2>&1 || true
  docker network rm "$network" >/dev/null 2>&1 || true
  rm -rf "$config"
}
trap cleanup EXIT
fail() { echo "✖ $1" >&2; docker logs "$network-caddy" >&2 2>&1 || true; exit 1; }

docker network create "$network" >/dev/null
for upstream in web:3000 backend:8080; do
  name="${upstream%%:*}"
  docker run -d --name "$network-$name" --network "$network" --network-alias "$name-blue" "$image" \
    caddy respond --listen ":${upstream#*:}" "$name xff={http.request.header.X-Forwarded-For}" >/dev/null
done
# DOMAIN=localhost: Caddy issues the certificate from its own local authority instead of Let's Encrypt.
docker run -d --name "$network-caddy" --network "$network" -p "127.0.0.1:$port:443" -p "127.0.0.1:$http_port:80" \
  -e DOMAIN=localhost -e ACME_EMAIL=ops@example.org -v "$config:/etc/caddy:ro" "$image" >/dev/null

for _ in $(seq 1 30); do
  curl -sk -o /dev/null "https://localhost:$port/" 2>/dev/null && break
  sleep 1
done

headers=$(curl -sk -D - -o /dev/null "https://localhost:$port/login")
echo "$headers" | grep -qi '^strict-transport-security: max-age=31536000; includeSubDomains' || fail "no HSTS header"
echo "$headers" | grep -qi '^server:' && fail "the Server header is sent"
[ "$(curl -s -o /dev/null -w '%{http_code}' "http://localhost:$http_port/login")" = 308 ] || fail "HTTP does not redirect"

backend=$(curl -sk -H "X-Forwarded-For: $forged" "https://localhost:$port/t/v1/events")
web=$(curl -sk -H "X-Forwarded-For: $forged" "https://localhost:$port/websites")
case "$backend" in "backend xff="*) ;; *) fail "/t/ did not reach the backend: $backend" ;; esac
case "$web" in "web xff="*) ;; *) fail "/websites did not reach the web app: $web" ;; esac
case "$backend$web" in *"$forged"*) fail "a forged X-Forwarded-For reached an upstream: $backend / $web" ;; esac
seen="${backend#backend xff=}"
[ -n "$seen" ] || fail "the backend received no X-Forwarded-For"

# Requests with a secret API key: the Stats API's and the event schemas' reads go to the backend, the rest to the web app.
site="0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e"
upstream() { curl -sk -X "$1" -H "Authorization: Bearer om_sk_test" "https://localhost:$port$2" | cut -d' ' -f1; }
for path in "/api/v1/sites/$site/stats/aggregate?range=7d" "/api/v1/sites/$site/event-schemas?limit=100" \
  "/api/v1/sites/$site/event-schemas/checkout.completed" "/api/v1/sites/$site/event-schemas/signup/versions" \
  "/api/v1/sites/$site/event-schemas/signup/versions/2"; do
  [ "$(upstream GET "$path")" = backend ] || fail "GET $path with a key did not reach the backend"
done
for request in "POST /api/v1/sites/$site/event-schemas" "PUT /api/v1/sites/$site/event-schemas/signup" \
  "DELETE /api/v1/sites/$site/event-schemas/signup" "GET /api/v1/sites/$site/event-schemas/signup/other" \
  "GET /api/v1/sites/$site/goals" "GET /api/v1/organizations"; do
  [ "$(upstream "${request%% *}" "${request#* }")" = web ] || fail "$request with a key reached the backend"
done
[ "$(curl -sk "https://localhost:$port/api/v1/sites/$site/event-schemas" | cut -d' ' -f1)" = web ] \
  || fail "the event schemas without a key reached the backend"

# Failed requests: Caddy's error log carries the request.
docker stop "$network-backend" >/dev/null
for _ in 1 2 3; do curl -sk -o /dev/null -H "X-Forwarded-For: $forged" "https://localhost:$port/t/v1/events"; done
sleep 1

logs=$(docker logs "$network-caddy" 2>&1)
echo "$logs" | grep -q '"logger":"http.log.access' || fail "no access log entries"
echo "$logs" | grep -q '"status":502' || fail "the failed requests were not logged"
for leak in "$forged" "$seen" '"remote_ip"' '"client_ip"' '"remote_port"' '"headers"' '"Cookie"' '"User-Agent"'; do
  echo "$logs" | grep -qF "$leak" && fail "Caddy's log contains $leak"
done

echo "✔ HSTS, redirect and routing; the backend saw the connection address, not the forged one; no address or header in $(echo "$logs" | wc -l | tr -d ' ') log lines"
