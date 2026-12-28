#!/usr/bin/env sh
# Tests deploy.sh with the production Compose files on this machine (issue #75): while deploy/send-events.mjs sends
# tracking events through Caddy without pause, it
# 1. deploys version B next to version A (blue → green),
# 2. tries a version whose backend never becomes healthy (it must be removed, and A keeps serving),
# 3. deploys A again (green → blue), the way a rollback works.
# Then every request must have got 202 with its event accepted (no 5xx, no connection error), ClickHouse must hold
# exactly the accepted events, and only the blue color may still run.
#
# The two versions are the same images under two tags; what is tested is the switch, not a change between versions.
# Needs Docker and Node.js. Caddy listens on two free ports the test picks (HTTP_PORT, HTTPS_PORT), not on 80 and
# 443, which CI machines sometimes have in use. Like deploy.sh on the server, it removes other tags of the
# ghcr.io/ndacyayisenga-droid/openmetrics-web and -backend images on this machine. Uses the Compose project names
# of production (openmetrics-prod, openmetrics-prod-blue, openmetrics-prod-green), so never run it on the production
# server.
#
# Usage: deploy/test-deploy.sh [web-image] [backend-image]   (default: openmetrics-web, openmetrics-backend)
set -eu

here="$(cd "$(dirname "$0")" && pwd)"
web_image="${1:-openmetrics-web}"
backend_image="${2:-openmetrics-backend}"
registry="ghcr.io/ndacyayisenga-droid"
caddy_image="$(sed -n 's/^ *image: \(caddy:.*\)$/\1/p' "$here/docker-compose.prod.yml")"
work="$(mktemp -d)"
generator=""

log() { echo "[test $(date -u +%H:%M:%S)] $*"; }
fail() { echo "[test $(date -u +%H:%M:%S)] ✖ $*" >&2; exit 1; }

docker compose ls --all --format json | grep -q '"openmetrics-prod' \
  && fail "a Compose project openmetrics-prod* exists; this test would replace it"

# A copy of the deploy directory, so that active.caddy and the settings stay out of the checkout.
mkdir "$work/caddy"
cp "$here/docker-compose.prod.yml" "$here/docker-compose.prod-app.yml" "$here/deploy.sh" "$work/"
cp "$here/caddy/Caddyfile" "$work/caddy/"
cp -R "$here/backup" "$here/clickhouse" "$work/"
mkdir "$work/postgres" && cp "$here/postgres/pg_hba.conf" "$work/postgres/"
# Two free ports for Caddy: the operating system names one for each listener, which is then closed again.
free_port() { node -e 'const s = require("net").createServer(); s.listen(0, () => { console.log(s.address().port); s.close(); })'; }
http_port="$(free_port)"
https_port="$(free_port)"
[ "$http_port" != "$https_port" ] || https_port="$(free_port)"
log "Caddy listens on ports $http_port (HTTP) and $https_port (HTTPS)"

cat > "$work/prod.env" <<EOF
HTTP_PORT=$http_port
HTTPS_PORT=$https_port
DOMAIN=localhost
ACME_EMAIL=ops@example.org
POSTGRES_PASSWORD=$(openssl rand -hex 16)
CLICKHOUSE_PASSWORD=$(openssl rand -hex 16)
AUTH_ZITADEL_ISSUER=http://127.0.0.1:9
AUTH_ZITADEL_ID=deploy-test
AUTH_ZITADEL_SECRET=deploy-test
AUTH_ZITADEL_PROJECT_ID=deploy-test
AUTH_SECRET=$(openssl rand -hex 32)
INGEST_RATE_LIMIT_PER_CLIENT=10000000
INGEST_RATE_LIMIT_PER_KEY=10000000
EOF
export ENV_FILE="$work/prod.env" DRAIN_SECONDS=5

for version in a b; do
  docker tag "$web_image" "$registry/openmetrics-web:deploy-test-$version"
  docker tag "$backend_image" "$registry/openmetrics-backend:deploy-test-$version"
done
# Its health check asks port 8080, where Caddy does not listen: never healthy.
docker image inspect "$caddy_image" >/dev/null 2>&1 || docker pull -q "$caddy_image" >/dev/null
docker tag "$web_image" "$registry/openmetrics-web:deploy-test-broken"
docker tag "$caddy_image" "$registry/openmetrics-backend:deploy-test-broken"

infra() { docker compose -f "$work/docker-compose.prod.yml" --env-file "$ENV_FILE" "$@"; }
cleanup() {
  [ -n "$generator" ] && kill "$generator" 2>/dev/null
  for color in blue green; do
    COLOR=$color IMAGE_TAG=unused docker compose -f "$work/docker-compose.prod-app.yml" --env-file "$ENV_FILE" \
      down -v >/dev/null 2>&1 || true
  done
  infra down -v >/dev/null 2>&1 || true
  for version in a b broken; do
    docker rmi "$registry/openmetrics-web:deploy-test-$version" "$registry/openmetrics-backend:deploy-test-$version" \
      >/dev/null 2>&1 || true
  done
  rm -rf "$work"
}
trap cleanup EXIT

log "Deploying version A"
"$work/deploy.sh" deploy-test-a

key="om_pk_$(openssl rand -hex 16)"
site="$(infra exec -T postgres psql -U openmetrics -d openmetrics -v ON_ERROR_STOP=1 -qtA <<EOF
WITH o AS (INSERT INTO organizations (name) VALUES ('Deploy test') RETURNING id),
     s AS (INSERT INTO sites (organization_id, name, timezone) SELECT id, 'Deploy test', 'UTC' FROM o RETURNING id),
     e AS (INSERT INTO environments (site_id, name) SELECT id, 'production' FROM s RETURNING id),
     k AS (INSERT INTO tracking_keys (environment_id, key) SELECT id, '$key' FROM e)
SELECT id FROM s;
EOF
)"
[ -n "$site" ] || fail "could not create the test site"

log "Sending events"
INSECURE=1 node "$here/send-events.mjs" "https://localhost:$https_port/t/v1/events" "$key" 16 > "$work/result.json" &
generator=$!
sleep 5

log "Deploying version B (blue → green)"
"$work/deploy.sh" deploy-test-b
sleep 5

log "Deploying a version that never becomes healthy"
if WAIT_SECONDS=30 "$work/deploy.sh" deploy-test-broken; then fail "the broken version was deployed"; fi
grep -qx 'import routes green' "$work/caddy/active.caddy" || fail "the failed deploy changed the route"
running() { docker ps --format '{{.Label "com.docker.compose.project"}}' | grep '^openmetrics-prod-' | sort -u | tr '\n' ' '; }
[ "$(running)" = "openmetrics-prod-green " ] || fail "the failed deploy left containers behind: $(running)"
sleep 5

log "Deploying version A again (green → blue)"
"$work/deploy.sh" deploy-test-a
sleep 5

# The serving version (A) and the replaced one (B) keep their images; the broken version's are removed.
has_image() { docker image inspect "$registry/openmetrics-$1:deploy-test-$2" >/dev/null 2>&1; }
for image in web backend; do
  has_image "$image" a || fail "the image $image of the serving version was removed"
  has_image "$image" b || fail "the image $image of the previous version was removed"
  ! has_image "$image" broken || fail "the image $image of the broken version was kept"
done

kill "$generator"
status=0
wait "$generator" || status=$?
generator=""
result="$(cat "$work/result.json")"
log "Load: $result"
[ "$status" -eq 0 ] || fail "not every request got 202 with its event accepted"

accepted="$(echo "$result" | sed -n 's/.*"accepted":\([0-9]*\).*/\1/p')"
stored="$(infra exec -T clickhouse sh -c \
  "clickhouse-client --user openmetrics --password \"\$CLICKHOUSE_PASSWORD\" --query \"SELECT count() FROM openmetrics.events WHERE site_id = '$site'\"")"
[ "$stored" = "$accepted" ] || fail "ClickHouse holds $stored events, $accepted were accepted"

grep -qx 'import routes blue' "$work/caddy/active.caddy" || fail "the route does not name blue"
[ "$(running)" = "openmetrics-prod-blue " ] || fail "expected only openmetrics-prod-blue to run, found: $(running)"

log "✔ $accepted events accepted and stored across three deploys and a failed one; no request failed"
