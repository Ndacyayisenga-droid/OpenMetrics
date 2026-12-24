#!/usr/bin/env sh
# The baseline load test (issue #81; tools/load/README.md, docs/capacity.md). On this machine it
# 1. starts the production Compose files with deploy.sh (Caddy, PostgreSQL, ClickHouse, the web app and the backend
#    with production's memory limits), with a stand-in identity provider (issuer.mjs) and the rate limits raised;
# 2. creates a site through the API (setup.mjs) and gives it SEED_EVENTS events of history (seed.sql);
# 3. runs k6 at each rate of INGEST_RATES (tracking requests per second, through Caddy over HTTPS) and of
#    DASHBOARD_RATES (dashboard views per second, eight stats requests each, against the backend), STEP_SECONDS each,
#    and records the containers' CPU and memory in the middle of every step;
# 4. writes the results to OUT_DIR: one JSON summary per step, docker stats, and report.md (report.mjs).
#
# Needs Docker, Node.js, ports 80 and 443 free, and the images openmetrics-web and openmetrics-backend (CI builds
# them). Uses production's Compose project names, so never run it on the production server.
#
# Usage: tools/load/run.sh
#   INGEST_RATES     default "250 500 1000 2000 4000"
#   DASHBOARD_RATES  default "1 2 5 10"
#   DASHBOARD_RANGE  default 30d
#   SEED_EVENTS      default 3000000 (over 30 days: a site with about 100,000 events a day)
#   STEP_SECONDS     default 60
#   OUT_DIR          default ./load-results
set -eu

here="$(cd "$(dirname "$0")" && pwd)"
deploy="$here/../../deploy"
registry="ghcr.io/ndacyayisenga-droid"
k6_image="grafana/k6:2.4.0"
ingest_rates="${INGEST_RATES-250 500 1000 2000 4000}"
dashboard_rates="${DASHBOARD_RATES-1 2 5 10}"
dashboard_range="${DASHBOARD_RANGE:-30d}"
seed_events="${SEED_EVENTS:-3000000}"
step="${STEP_SECONDS:-60}"
out="$(mkdir -p "${OUT_DIR:-load-results}" && cd "${OUT_DIR:-load-results}" && pwd)"
work="$(mktemp -d)"
# k6 runs as an unprivileged user in its container and writes its summaries here.
chmod 777 "$out"

log() { echo "[load $(date -u +%H:%M:%S)] $*"; }
fail() { echo "[load $(date -u +%H:%M:%S)] ✖ $*" >&2; exit 1; }

docker compose ls --all --format json | grep -q '"openmetrics-prod' \
  && fail "a Compose project openmetrics-prod* exists; this test would replace it"

mkdir "$work/caddy"
cp "$deploy/docker-compose.prod.yml" "$deploy/docker-compose.prod-app.yml" "$deploy/deploy.sh" "$work/"
cp "$deploy/caddy/Caddyfile" "$work/caddy/"
cp -R "$deploy/backup" "$deploy/clickhouse" "$work/"
clickhouse_password="$(openssl rand -hex 16)"
cat > "$work/prod.env" <<EOF
DOMAIN=localhost
ACME_EMAIL=ops@example.org
POSTGRES_PASSWORD=$(openssl rand -hex 16)
CLICKHOUSE_PASSWORD=$clickhouse_password
AUTH_ZITADEL_ISSUER=http://load-issuer:8080
AUTH_ZITADEL_ID=load-test
AUTH_ZITADEL_SECRET=load-test
AUTH_ZITADEL_PROJECT_ID=load-test
AUTH_SECRET=$(openssl rand -hex 32)
INGEST_RATE_LIMIT_PER_CLIENT=100000000
INGEST_RATE_LIMIT_PER_KEY=100000000
EOF
export ENV_FILE="$work/prod.env"

docker tag openmetrics-web "$registry/openmetrics-web:load-test"
docker tag openmetrics-backend "$registry/openmetrics-backend:load-test"

infra() { docker compose -f "$work/docker-compose.prod.yml" --env-file "$ENV_FILE" "$@"; }
cleanup() {
  docker rm -f om-load-issuer >/dev/null 2>&1 || true
  for color in blue green; do
    COLOR=$color IMAGE_TAG=unused docker compose -f "$work/docker-compose.prod-app.yml" --env-file "$ENV_FILE" \
      down -v >/dev/null 2>&1 || true
  done
  infra down -v >/dev/null 2>&1 || true
  docker rmi "$registry/openmetrics-web:load-test" "$registry/openmetrics-backend:load-test" >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap cleanup EXIT

log "Starting the production stack"
"$work/deploy.sh" load-test

# Node.js from the web image, so the test needs no other image.
node_in_stack() {
  docker run --rm --network openmetrics-edge -v "$here:/load:ro" --entrypoint node "$@"
}
docker run -d --name om-load-issuer --network openmetrics-edge --network-alias load-issuer -v "$here:/load:ro" \
  -e ISSUER=http://load-issuer:8080 -e AUDIENCE=load-test -e PORT=8080 --entrypoint node openmetrics-web /load/issuer.mjs >/dev/null

log "Creating the site"
for attempt in 1 2 3 4 5 6 7 8 9 10; do
  if site="$(node_in_stack -e ISSUER_URL=http://load-issuer:8080 -e API_URL=http://backend-blue:8080 openmetrics-web \
      /load/setup.mjs 2>"$work/setup.err")"; then break; fi
  [ "$attempt" = 10 ] && { cat "$work/setup.err" >&2; fail "could not create the site"; }
  sleep 3
done
site_id="$(echo "$site" | node -pe 'JSON.parse(require("fs").readFileSync(0, "utf8")).siteId')"
key="$(echo "$site" | node -pe 'JSON.parse(require("fs").readFileSync(0, "utf8")).trackingKey')"
log "Site $site_id"

log "Seeding $seed_events events of history"
seed_started=$(date +%s)
infra exec -T clickhouse clickhouse-client --user openmetrics --password "$clickhouse_password" \
  --param_site="$site_id" --param_events="$seed_events" --param_days=30 --multiquery < "$here/seed.sql"
infra exec -T clickhouse clickhouse-client --user openmetrics --password "$clickhouse_password" \
  --query "OPTIMIZE TABLE openmetrics.events FINAL"
log "Seeded in $(( $(date +%s) - seed_started )) s"

# Runs one k6 step; records docker stats halfway through.
k6_step() {
  name="$1"
  shift
  ( sleep $(( step / 2 )); docker stats --no-stream --format '{{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}' \
      | grep openmetrics-prod | sort > "$out/$name.stats" ) &
  stats=$!
  docker run --rm --network openmetrics-edge -v "$here:/load:ro" -v "$out:/out" -e DURATION="${step}s" \
    -e OUT="/out/$name.json" "$@" || true
  wait "$stats" || true
}

for rate in $ingest_rates; do
  log "Ingest: $rate requests per second"
  k6_step "ingest-$rate" -e RATE="$rate" -e INGEST_URL=https://localhost/t/v1/events -e TRACKING_KEY="$key" \
    -e CADDY_ADDRESS=172.30.0.2 "$k6_image" run --quiet /load/ingest.js
done

sleep 10  # Accepted events are written to ClickHouse in batches.
events="$(infra exec -T clickhouse clickhouse-client --user openmetrics --password "$clickhouse_password" \
  --query "SELECT count() FROM openmetrics.events WHERE site_id = toUUID('$site_id') AND ingest_version != 'load-test'")"
echo "{\"stored_tracked_events\": $events, \"seed_events\": $seed_events, \"step_seconds\": $step}" > "$out/totals.json"
log "Events stored from the ingest steps: $events"

for rate in $dashboard_rates; do
  log "Dashboard: $rate views per second ($dashboard_range)"
  k6_step "dashboard-$rate" -e RATE="$rate" -e RANGE="$dashboard_range" -e API_URL=http://backend-blue:8080 \
    -e TOKEN_URL=http://load-issuer:8080/token -e SITE_ID="$site_id" "$k6_image" run --quiet /load/dashboard.js
done

docker logs openmetrics-prod-blue-backend-1 > "$out/backend.log" 2>&1 || true
docker info --format '{{.NCPU}} CPUs, {{.MemTotal}} bytes of memory' > "$out/machine.txt"
node "$here/report.mjs" "$out" > "$out/report.md"
cat "$out/report.md"
