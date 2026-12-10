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
echo "Starting Radpa from origin/master at ${revision}"
BUILD_REVISION="$revision" docker compose \
  --project-directory "$runtime_dir" \
  -f "$runtime_dir/compose.yaml" \
  -p radpa \
  up -d --build elasticsearch kibana app
