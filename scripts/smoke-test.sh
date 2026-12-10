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

for index in radpa-demo-error-logs radpa-demo-traces radpa-demo-metrics; do
  count=$(curl --silent --show-error --fail --max-time 10 "$elastic_url/$index/_count" |
    python3 -c 'import json,sys; print(json.load(sys.stdin)["count"])')
  if [[ "$count" -lt 1 ]]; then
    echo "FAIL  $index has no demo documents" >&2
    exit 1
  fi
  printf 'OK  %s (%s documents)\n' "$index" "$count"
done

check_stream() {
  local pattern="$1" label="$2" response
  response=$(curl --silent --show-error --fail --max-time 10 "$elastic_url/_data_stream/$pattern")
  python3 -c 'import json,sys; d=json.load(sys.stdin); sys.exit(0 if d.get("data_streams") else 1)' <<<"$response" || {
    echo "FAIL  no $label data stream matches $pattern" >&2
    exit 1
  }
  printf 'OK  %s data stream present\n' "$label"
}

check_stream 'traces-apm-*' "APM trace"
check_stream 'metrics-apm.app.*-default' "APM app metric"

trace_count=$(curl --silent --show-error --fail --max-time 10 \
  -H 'Content-Type: application/json' \
  -d '{"query":{"term":{"trace.id":"00000000000000000000000000000042"}}}' \
  "$elastic_url/traces-apm-*/_count" |
  python3 -c 'import json,sys; print(json.load(sys.stdin)["count"])')
if [[ "$trace_count" -lt 2 ]]; then
  echo "FAIL  expected APM transaction and span for demo trace (found $trace_count)" >&2
  exit 1
fi
printf 'OK  APM demo trace (%s events)\n' "$trace_count"

metric_count=$(curl --silent --show-error --fail --max-time 10 \
  "$elastic_url/metrics-apm.app.*-default/_count" |
  python3 -c 'import json,sys; print(json.load(sys.stdin)["count"])')
if [[ "$metric_count" -lt 1 ]]; then
  echo "FAIL  APM app metric stream has no demo documents" >&2
  exit 1
fi
printf 'OK  APM app metrics (%s documents)\n' "$metric_count"

echo "Smoke test passed."
