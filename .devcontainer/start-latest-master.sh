#!/usr/bin/env bash
set -euo pipefail

repo_root="$(git rev-parse --show-toplevel)"
runtime_dir="${HOME}/.cache/radpa-master-runtime"

git -C "$repo_root" fetch --prune origin master
mkdir -p "$(dirname "$runtime_dir")"

if git -C "$runtime_dir" rev-parse --git-dir >/dev/null 2>&1; then
  git -C "$runtime_dir" fetch origin master
  git -C "$runtime_dir" reset --hard origin/master
else
  git -C "$repo_root" worktree prune
  git -C "$repo_root" worktree add --detach "$runtime_dir" origin/master
fi

revision="$(git -C "$runtime_dir" rev-parse HEAD)"
WATCHER_PID_FILE="$runtime_dir/watch.pid"
if [[ ! -s "$WATCHER_PID_FILE" ]] || ! kill -0 "$(cat "$WATCHER_PID_FILE")" 2>/dev/null; then
  nohup bash "$repo_root/.devcontainer/watch-master-image.sh" >/tmp/radpa-master-watch.log 2>&1 &
  echo "$!" > "$WATCHER_PID_FILE"
fi

image="ghcr.io/bahar-zlfghr/radpa:sha-${revision}"
compose=(docker compose --project-directory "$runtime_dir" -f "$runtime_dir/compose.yaml" -p radpa)

echo "Starting Radpa from origin/master at ${revision}"
"${compose[@]}" up -d elasticsearch kibana apm-server
"${compose[@]}" build demo-seed

if docker pull "$image"; then
  echo "Using published package ${image}"
  RADPA_APP_IMAGE="$image" "${compose[@]}" up -d --no-build app
else
  echo "The exact master package is not published yet; building this revision locally."
  BUILD_REVISION="$revision" RADPA_APP_IMAGE="radpa/app:${revision:0:12}" \
    "${compose[@]}" up -d --build app
fi

for attempt in $(seq 1 60); do
  if version_response="$(curl --fail --silent --max-time 2 http://127.0.0.1:8781/api/version 2>/dev/null)" \
      && grep -Eq "\"revision\"[[:space:]]*:[[:space:]]*\"${revision}\"" <<<"$version_response"; then
    printf '%s\n' "$version_response"
        WATCHER_PID_FILE="${HOME}/.cache/radpa-master-runtime/watch.pid"
    if [[ ! -s "$WATCHER_PID_FILE" ]] || ! kill -0 "$(cat "$WATCHER_PID_FILE")" 2>/dev/null; then
      nohup bash "$repo_root/.devcontainer/watch-master-image.sh" >/tmp/radpa-master-watch.log 2>&1 &
      echo "$!" > "$WATCHER_PID_FILE"
    fi
    exit 0
  fi
  sleep 2
done

echo "Radpa did not report the expected revision ${revision} on /api/version." >&2
exit 1
