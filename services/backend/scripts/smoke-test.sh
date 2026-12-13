#!/usr/bin/env sh
# Starts the backend image against PostgreSQL and ClickHouse of the local stack
# (deploy/docker-compose.yml) and waits until /actuator/health reports UP, the role is logged and the
# migrations of both databases are applied. Leaves the stack running.
# Usage: services/backend/scripts/smoke-test.sh [image] [role]
set -eu

image="${1:-openmetrics-backend}"
role="${2:-all}"
name="openmetrics-backend-smoke-$$"
port="${SMOKE_PORT:-18080}"
compose="docker compose -f $(cd "$(dirname "$0")/../../.." && pwd)/deploy/docker-compose.yml"

$compose up -d --wait postgres clickhouse >/dev/null 2>&1
network="$($compose ps -q postgres | xargs docker inspect --format '{{range $k, $v := .NetworkSettings.Networks}}{{$k}}{{end}}')"

cleanup() { docker rm -f "$name" >/dev/null 2>&1 || true; }
trap cleanup EXIT

docker run -d --name "$name" --network "$network" -p "127.0.0.1:$port:8080" \
  -e "OPENMETRICS_ROLE=$role" \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://postgres:5432/openmetrics \
  -e OPENMETRICS_CLICKHOUSE_URL=jdbc:clickhouse://clickhouse:8123/openmetrics \
  "$image" >/dev/null

for _ in $(seq 1 90); do
  if body=$(curl -fsS "http://127.0.0.1:$port/actuator/health" 2>/dev/null); then
    case "$body" in
      *'"status":"UP"'*)
        logs=$(docker logs "$name" 2>&1)
        if echo "$logs" | grep -qi "running in role $role" \
          && [ "$(echo "$logs" | grep -c 'Successfully applied\|Schema .* is up to date')" -ge 2 ]; then
          echo "Health: $body"
          echo "Role: $role"
          echo "Migrations: PostgreSQL and ClickHouse applied"
          exit 0
        fi
        ;;
    esac
  fi
  sleep 1
done

echo "The backend did not report UP in role $role, with migrations applied, within 90 seconds." >&2
docker logs "$name" >&2
exit 1
