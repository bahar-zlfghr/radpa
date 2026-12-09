#!/usr/bin/env bash
set -euo pipefail

elastic="http://127.0.0.1:9200"
index="radpa-demo-error-logs"
if ! curl --silent --fail --head "$elastic/$index" >/dev/null; then
  curl --silent --show-error --fail-with-body -X PUT "$elastic/$index" \
    -H 'Content-Type: application/json' --data-binary @- <<'JSON'
{"mappings":{"properties":{"@timestamp":{"type":"date"},"requestID":{"type":"keyword"},"log":{"properties":{"level":{"type":"keyword"}}}}}}
JSON
fi

response=$(curl --silent --show-error --fail-with-body -X POST "$elastic/$index/_bulk?refresh=wait_for" \
  -H 'Content-Type: application/x-ndjson' --data-binary @- <<EOF_DATA
{"index":{"_id":"invoice-error"}}
{"@timestamp":"$(date -u +%FT%TZ)","requestID":"radpa-demo-42","log":{"level":"error"},"service":{"name":"invoice"},"error":{"type":"SQLIntegrityConstraintViolationException","summary":"ذخیرهٔ فاکتور به دلیل تکراری بودن شمارهٔ فاکتور و نقض محدودیت یکتایی رد شد."}}
{"index":{"_id":"invoice-info"}}
{"@timestamp":"$(date -u +%FT%TZ)","requestID":"radpa-demo-42","log":{"level":"info"},"service":{"name":"invoice"},"message":"شروع ذخیرهٔ فاکتور"}
{"index":{"_id":"unrelated-error"}}
{"@timestamp":"$(date -u +%FT%TZ)","requestID":"radpa-demo-99","log":{"level":"error"},"service":{"name":"payments"},"error":{"type":"TimeoutException","summary":"پاسخ سرویس پرداخت در مهلت مقرر دریافت نشد."}}
EOF_DATA
)
python3 -c 'import json, sys; data = json.load(sys.stdin); sys.exit("Elasticsearch rejected one or more demo documents") if data["errors"] else print("Seeded three demo logs in radpa-demo-error-logs")' <<<"$response"
