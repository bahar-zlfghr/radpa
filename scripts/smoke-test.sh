#!/usr/bin/env bash
set -euo pipefail

base_url="${RADPA_URL:-http://127.0.0.1:8781}"
elastic_url="${ELASTIC_URL:-http://127.0.0.1:9200}"
kibana_url="${KIBANA_URL:-http://127.0.0.1:5601}"
apm_url="${APM_URL:-http://127.0.0.1:8200}"

check_http() {
  local label="$1" url="$2"
  for _ in {1..30}; do
    if curl --silent --fail --max-time 10 "$url" >/dev/null; then
      printf 'OK  %s\n' "$label"
      return
    fi
    sleep 2
  done
  echo "FAIL  $label did not become ready at $url" >&2
  return 1
}

check_http "Radpa health" "$base_url/api/health"
check_http "Elasticsearch" "$elastic_url/_cluster/health"
check_http "Kibana status" "$kibana_url/api/status"
check_http "APM Server intake" "$apm_url/"

echo "Smoke test passed."
