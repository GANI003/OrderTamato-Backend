#!/usr/bin/env bash
# Run on the server from the repo root: ./deploy/deploy.sh
set -euo pipefail
cd "$(dirname "$0")/.."
git pull --ff-only
docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env up -d --build
docker image prune -f
DOMAIN=$(grep '^DOMAIN=' deploy/.env | cut -d= -f2)
echo "Waiting for the app to start..."
for i in $(seq 1 30); do
  if curl -fsS "https://$DOMAIN/actuator/health" >/dev/null 2>&1; then
    echo "UP: https://$DOMAIN/docs"; exit 0
  fi
  sleep 4
done
echo "App did not become healthy; check: docker compose -f deploy/docker-compose.prod.yml logs app"; exit 1
