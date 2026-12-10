#!/usr/bin/env bash
set -euo pipefail

repo_root="$(git rev-parse --show-toplevel)"
runtime_dir="${HOME}/.cache/radpa-master-runtime"

while sleep 60; do
  git -C "$repo_root" fetch --quiet origin master || continue
  target_revision="$(git -C "$repo_root" rev-parse origin/master)"
  current_revision="$(git -C "$runtime_dir" rev-parse HEAD 2>/dev/null || true)"
  if [[ "$target_revision" == "$current_revision" ]]; then
    continue
  fi
  echo "Master moved to $target_revision; refreshing the Codespace runtime."
  bash "$repo_root/.devcontainer/start-latest-master.sh" || echo "Refresh failed; will retry next interval." >&2
done
