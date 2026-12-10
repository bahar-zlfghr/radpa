#!/usr/bin/env bash
set -euo pipefail

IMAGE=ghcr.io/bahar-zlfghr/radpa:latest
CONTAINER=radpa-app
NETWORK=radpa_default

while sleep 60; do
  docker pull "$IMAGE" || continue
  image_id=$(docker image inspect --format '{{.Id}}' "$IMAGE")
  running_id=$(docker inspect --format '{{.Image}}' "$CONTAINER" 2>/dev/null || true)
  if [[ -n "$running_id" && "$image_id" == "$running_id" ]]; then
    continue
  fi
  docker compose up -d elasticsearch kibana
  docker rm -f "$CONTAINER" >/dev/null 2>&1 || true
  docker run -d --name "$CONTAINER" --restart unless-stopped \
    --network "$NETWORK" -p 0.0.0.0:8781:8781 \
    -e ELASTICSEARCH_URL=http://elasticsearch:9200 "$IMAGE"
done
