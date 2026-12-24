#!/usr/bin/env sh
# Deploys one version to production without downtime (ADR 011, docs/production.md "Deploying"):
# 1. starts Caddy and the databases (docker-compose.prod.yml) if they are not running; it never recreates them,
#    because that would interrupt traffic (changing them is a separate step, see docs/production.md). The backup job
#    is rebuilt and, if it changed, recreated;
# 2. starts the web app and the backend of the new version in the other color (docker-compose.prod-app.yml), next to
#    the running one, and waits until both are healthy. If they do not get healthy, it removes them and stops: the
#    running color keeps serving;
# 3. switches Caddy to the new color: rewrites caddy/active.caddy and runs `caddy reload`, which keeps the
#    connections open and lets requests in progress finish on the old color;
# 4. waits DRAIN_SECONDS, then stops the old color. Its backend finishes the requests it has accepted before it exits
#    (graceful shutdown).
# Rolling back is deploying the previous commit the same way.
#
# Usage, on the server from any directory: deploy.sh <image-tag>
#   image-tag      the full commit SHA whose images CI pushed to GHCR (deploy/README.md, "Images")
#   ENV_FILE       the settings (deploy/prod.env.example); default /etc/openmetrics/prod.env
#   DRAIN_SECONDS  how long the old color gets for requests in progress after the switch; default 10
#   WAIT_SECONDS   how long the new color gets to become healthy; default 300
set -eu

tag="${1:?usage: deploy.sh <image-tag>, the full commit SHA whose images CI pushed}"
here="$(cd "$(dirname "$0")" && pwd)"
env_file="${ENV_FILE:-/etc/openmetrics/prod.env}"
drain="${DRAIN_SECONDS:-10}"
wait_seconds="${WAIT_SECONDS:-300}"
cd "$here"

log() { echo "[deploy $(date -u +%H:%M:%S)] $*"; }
fail() { echo "[deploy $(date -u +%H:%M:%S)] ✖ $*" >&2; exit 1; }

[ -r "$env_file" ] || fail "cannot read the settings in $env_file (set ENV_FILE)"

# One deploy at a time.
lock="$here/.deploy.lock"
mkdir "$lock" 2>/dev/null || fail "another deploy is running; if none is, an interrupted one left $lock: remove it"
trap 'rmdir "$lock"' EXIT

infra() { docker compose -f docker-compose.prod.yml --env-file "$env_file" "$@"; }
app() {
  _color="$1"
  shift
  COLOR="$_color" IMAGE_TAG="$tag" docker compose -f docker-compose.prod-app.yml --env-file "$env_file" "$@"
}
# Every container of the color reports healthy. Checked separately because `up --wait` has been seen to succeed when
# its timeout ran out while a container was still starting, which would switch Caddy to a version that is not ready.
all_healthy() {
  _ids="$(app "$1" ps -q)"
  [ -n "$_ids" ] || return 1
  # shellcheck disable=SC2086
  _states="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' $_ids)" || return 1
  ! printf '%s\n' "$_states" | grep -qvx healthy
}
route_to() {
  printf 'import routes %s\n' "$1" > caddy/active.caddy.new
  mv caddy/active.caddy.new caddy/active.caddy
}

active="$(sed -n 's/^import routes \([a-z]*\)$/\1/p' caddy/active.caddy 2>/dev/null || true)"
case "$active" in
  blue) next=green ;;
  green) next=blue ;;
  "")
    # The first deploy: Caddy needs active.caddy to start, and answers 502 until the first color is healthy.
    next=blue
    route_to "$next"
    ;;
  *) fail "caddy/active.caddy names an unknown color: $active" ;;
esac

log "Starting Caddy and the databases if they are not running"
# The backup job is built here from ./backup; it holds no traffic, so it is recreated whenever its image changed.
infra build -q backup
infra up -d --wait --no-recreate
infra up -d --no-deps backup

log "Starting $next with $tag${active:+ next to $active}"
if ! app "$next" up -d --wait --wait-timeout "$wait_seconds" || ! all_healthy "$next"; then
  app "$next" ps -a >&2 || true
  app "$next" logs --tail 50 >&2 || true
  app "$next" down >&2 || true
  [ -n "$active" ] && fail "$next did not become healthy and was removed; $active keeps serving"
  fail "$next did not become healthy and was removed"
fi

if [ -n "$active" ]; then
  log "Switching Caddy from $active to $next"
  route_to "$next"
  if ! infra exec -T caddy caddy reload --config /etc/caddy/Caddyfile --adapter caddyfile; then
    route_to "$active"
    app "$next" down >&2 || true
    fail "Caddy did not accept the switch; $active keeps serving"
  fi

  log "Letting $active finish its requests for ${drain}s, then stopping it"
  sleep "$drain"
  app "$active" down
else
  # Applies a changed Caddyfile; the route already names the first color.
  infra exec -T caddy caddy reload --config /etc/caddy/Caddyfile --adapter caddyfile
fi

log "✔ $next serves $tag"
