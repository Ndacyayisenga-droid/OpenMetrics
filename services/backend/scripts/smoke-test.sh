#!/usr/bin/env sh
# Starts the backend image and waits until /actuator/health reports UP.
# Usage: services/backend/scripts/smoke-test.sh [image] [role]
set -eu

image="${1:-openmetrics-backend}"
role="${2:-all}"
name="openmetrics-backend-smoke-$$"
port="${SMOKE_PORT:-18080}"

cleanup() { docker rm -f "$name" >/dev/null 2>&1 || true; }
trap cleanup EXIT

docker run -d --name "$name" -p "127.0.0.1:$port:8080" -e "OPENMETRICS_ROLE=$role" "$image" >/dev/null

for _ in $(seq 1 60); do
  if body=$(curl -fsS "http://127.0.0.1:$port/actuator/health" 2>/dev/null); then
    case "$body" in
      *'"status":"UP"'*)
        echo "Health: $body"
        if docker logs "$name" 2>&1 | grep -qi "running in role $role"; then
          echo "Role: $role"
          exit 0
        fi
        ;;
    esac
  fi
  sleep 1
done

echo "The backend did not report UP in role $role within 60 seconds." >&2
docker logs "$name" >&2
exit 1
