#!/usr/bin/env bash
set -euo pipefail

elastic="${ELASTIC_URL:-http://127.0.0.1:9200}"
logs_index="radpa-demo-error-logs"
traces_index="radpa-demo-traces"
metrics_index="radpa-demo-metrics"

ensure_index() {
  local name="$1" mapping="$2"
  if ! curl --silent --fail "$elastic/$name" >/dev/null; then
    curl --silent --show-error --fail-with-body -X PUT "$elastic/$name" \
      -H 'Content-Type: application/json' --data-binary "$mapping" >/dev/null
  fi
}

seed_bulk() {
  local name="$1" documents="$2" response
  response=$(curl --silent --show-error --fail-with-body -X POST \
    "$elastic/$name/_bulk?refresh=wait_for" -H 'Content-Type: application/x-ndjson' \
    --data-binary "$documents"$'\n')
  if [[ "$response" != *'"errors":false'* ]]; then
    printf '%s\n' "$response" >&2
    echo "Elasticsearch rejected one or more demo documents in $name" >&2
    exit 1
  fi
}

ensure_index "$logs_index" '{"mappings":{"properties":{"@timestamp":{"type":"date"},"requestID":{"type":"keyword"},"trace":{"properties":{"id":{"type":"keyword"}}},"log":{"properties":{"level":{"type":"keyword"}}}}}}'
ensure_index "$traces_index" '{"mappings":{"properties":{"@timestamp":{"type":"date"},"request":{"properties":{"id":{"type":"keyword"}}},"trace":{"properties":{"id":{"type":"keyword"}}},"service":{"properties":{"name":{"type":"keyword"},"environment":{"type":"keyword"}}}}}}'
ensure_index "$metrics_index" '{"mappings":{"properties":{"@timestamp":{"type":"date"},"service":{"properties":{"name":{"type":"keyword"},"environment":{"type":"keyword"}}}}}}'

now_epoch=$(date -u +%s)
event_time=$(date -u -d "@$now_epoch" +%Y-%m-%dT%H:%M:%SZ)
baseline_time=$(date -u -d "@$((now_epoch - 240))" +%Y-%m-%dT%H:%M:%SZ)

logs=$(cat <<EOF_DATA
{"index":{"_id":"invoice-start"}}
{"@timestamp":"$event_time","ecs":{"version":"8.17.0"},"event":{"kind":"event","category":["database"],"type":["info"],"dataset":"invoice.log","action":"invoice.persist"},"http":{"request":{"id":"radpa-demo-42","method":"POST"}},"requestID":"radpa-demo-42","trace":{"id":"00000000000000000000000000000042"},"transaction":{"id":"0000000000000042"},"service":{"name":"invoice","environment":"demo","version":"demo-1.0.0"},"log":{"level":"info","logger":"ir.riton.invoice.InvoiceService"},"message":"شروع ذخیرهٔ فاکتور ساختگی"}
{"index":{"_id":"invoice-info"}}
{"@timestamp":"$event_time","ecs":{"version":"8.17.0"},"event":{"kind":"event","dataset":"invoice.log","action":"invoice.validate"},"http":{"request":{"id":"radpa-demo-42","method":"POST"}},"requestID":"radpa-demo-42","trace":{"id":"00000000000000000000000000000042"},"transaction":{"id":"0000000000000042"},"service":{"name":"invoice","environment":"demo","version":"demo-1.0.0"},"log":{"level":"info","logger":"ir.riton.invoice.InvoiceService"},"message":"اعتبارسنجی فاکتور ساختگی انجام شد"}
{"index":{"_id":"invoice-error"}}
{"@timestamp":"$event_time","ecs":{"version":"8.17.0"},"event":{"kind":"event","category":["database"],"type":["error"],"outcome":"failure","dataset":"invoice.log","action":"invoice.persist"},"http":{"request":{"id":"radpa-demo-42","method":"POST"},"response":{"status_code":500}},"requestID":"radpa-demo-42","trace":{"id":"00000000000000000000000000000042"},"transaction":{"id":"0000000000000042"},"service":{"name":"invoice","environment":"demo","version":"demo-1.0.0"},"log":{"level":"error","logger":"ir.riton.invoice.InvoiceRepository"},"message":"ذخیرهٔ فاکتور ساختگی به دلیل شمارهٔ تکراری و نقض محدودیت یکتایی رد شد.","error":{"type":"SQLIntegrityConstraintViolationException","summary":"ذخیرهٔ فاکتور ساختگی به دلیل شمارهٔ تکراری و نقض محدودیت یکتایی رد شد.","message":"duplicate invoice number","stack_trace":"ir.riton.invoice.InvoiceRepository.save(InvoiceRepository.java:84)\\norg.hibernate.exception.ConstraintViolationException: duplicate invoice number"}}
{"index":{"_id":"unrelated-error"}}
{"@timestamp":"$event_time","ecs":{"version":"8.17.0"},"event":{"kind":"event","category":["web"],"type":["error"],"outcome":"failure","dataset":"payments.log","action":"payment.request"},"http":{"request":{"id":"radpa-demo-99","method":"POST"},"response":{"status_code":504}},"requestID":"radpa-demo-99","trace":{"id":"00000000000000000000000000000099"},"transaction":{"id":"0000000000000099"},"service":{"name":"payments","environment":"demo","version":"demo-1.0.0"},"log":{"level":"error","logger":"ir.riton.payment.PaymentClient"},"message":"پاسخ ساختگی سرویس پرداخت در مهلت مقرر دریافت نشد.","error":{"type":"TimeoutException","summary":"پاسخ ساختگی سرویس پرداخت در مهلت مقرر دریافت نشد.","message":"synthetic payment timeout"}}
EOF_DATA
)

traces=$(cat <<EOF_DATA
{"index":{"_id":"invoice-transaction"}}
{"@timestamp":"$event_time","processor":{"name":"transaction","event":"transaction"},"event":{"outcome":"failure"},"http":{"request":{"id":"radpa-demo-42","method":"POST"},"response":{"status_code":500}},"requestID":"radpa-demo-42","trace":{"id":"00000000000000000000000000000042"},"transaction":{"id":"0000000000000042","name":"POST /invoices","type":"request","duration":{"us":1675000},"sampled":true},"service":{"name":"invoice","environment":"demo","version":"demo-1.0.0"},"error":{"type":"SQLIntegrityConstraintViolationException","message":"duplicate invoice number","stack_trace":"InvoiceRepository.save(InvoiceRepository.java:84)\\nInvoiceService.create(InvoiceService.java:51)"}}
{"index":{"_id":"invoice-db-span"}}
{"@timestamp":"$event_time","processor":{"name":"transaction","event":"span"},"event":{"outcome":"failure"},"http":{"request":{"id":"radpa-demo-42","method":"POST"}},"requestID":"radpa-demo-42","trace":{"id":"00000000000000000000000000000042"},"transaction":{"id":"0000000000000042","name":"POST /invoices","type":"request"},"parent":{"id":"0000000000000042"},"span":{"id":"0000000000000043","name":"INSERT invoices","type":"db","subtype":"mysql","action":"query","duration":{"us":1620000}},"service":{"name":"invoice","environment":"demo","version":"demo-1.0.0"},"error":{"type":"ConstraintViolationException","message":"unique constraint violated"}}
{"index":{"_id":"unrelated-transaction"}}
{"@timestamp":"$event_time","processor":{"name":"transaction","event":"transaction"},"event":{"outcome":"failure"},"http":{"request":{"id":"radpa-demo-99","method":"POST"},"response":{"status_code":504}},"requestID":"radpa-demo-99","trace":{"id":"00000000000000000000000000000099"},"transaction":{"id":"0000000000000099","name":"POST /payments","type":"request","duration":{"us":500000}},"service":{"name":"payments","environment":"demo","version":"demo-1.0.0"},"error":{"type":"TimeoutException","message":"synthetic timeout"}}
EOF_DATA
)

metrics=$(cat <<EOF_DATA
{"index":{"_id":"invoice-metrics-baseline"}}
{"@timestamp":"$baseline_time","ecs":{"version":"8.17.0"},"event":{"kind":"metric","module":"system","dataset":"system.cpu"},"service":{"name":"invoice","environment":"demo","version":"demo-1.0.0"},"host":{"name":"invoice-demo-node-1"},"metricset":{"name":"cpu","period":60000},"system":{"cpu":{"total":{"pct":0.14,"norm":{"pct":0.14}}}}}
{"index":{"_id":"invoice-metrics-at-error"}}
{"@timestamp":"$event_time","ecs":{"version":"8.17.0"},"event":{"kind":"metric","module":"system","dataset":"system.cpu"},"service":{"name":"invoice","environment":"demo","version":"demo-1.0.0"},"host":{"name":"invoice-demo-node-1"},"metricset":{"name":"cpu","period":60000},"system":{"cpu":{"total":{"pct":0.91,"norm":{"pct":0.91}}}}}
{"index":{"_id":"invoice-memory-baseline"}}
{"@timestamp":"$baseline_time","ecs":{"version":"8.17.0"},"event":{"kind":"metric","module":"system","dataset":"system.memory"},"service":{"name":"invoice","environment":"demo","version":"demo-1.0.0"},"host":{"name":"invoice-demo-node-1"},"metricset":{"name":"memory","period":60000},"system":{"memory":{"actual":{"used":{"bytes":536870912,"pct":0.28}}}}}
{"index":{"_id":"invoice-memory-error"}}
{"@timestamp":"$event_time","ecs":{"version":"8.17.0"},"event":{"kind":"metric","module":"system","dataset":"system.memory"},"service":{"name":"invoice","environment":"demo","version":"demo-1.0.0"},"host":{"name":"invoice-demo-node-1"},"metricset":{"name":"memory","period":60000},"system":{"memory":{"actual":{"used":{"bytes":1503238553,"pct":0.79}}}}}
{"index":{"_id":"invoice-jvm-baseline"}}
{"@timestamp":"$baseline_time","ecs":{"version":"8.17.0"},"event":{"kind":"metric","module":"jvm","dataset":"jvm.memory"},"service":{"name":"invoice","environment":"demo","version":"demo-1.0.0"},"host":{"name":"invoice-demo-node-1"},"metricset":{"name":"jvm","period":60000},"jvm":{"memory":{"heap":{"used":536870912,"max":2147483648}},"gc":{"collection":{"count":4}}}}
{"index":{"_id":"invoice-jvm-error"}}
{"@timestamp":"$event_time","ecs":{"version":"8.17.0"},"event":{"kind":"metric","module":"jvm","dataset":"jvm.memory"},"service":{"name":"invoice","environment":"demo","version":"demo-1.0.0"},"host":{"name":"invoice-demo-node-1"},"metricset":{"name":"jvm","period":60000},"jvm":{"memory":{"heap":{"used":1610612736,"max":2147483648}},"gc":{"collection":{"count":22}}}}
{"index":{"_id":"payments-metrics"}}
{"@timestamp":"$event_time","ecs":{"version":"8.17.0"},"event":{"kind":"metric","module":"system","dataset":"system.cpu"},"service":{"name":"payments","environment":"demo","version":"demo-1.0.0"},"host":{"name":"payments-demo-node-1"},"metricset":{"name":"cpu","period":60000},"system":{"cpu":{"total":{"pct":0.35,"norm":{"pct":0.35}}}}}
EOF_DATA
)

seed_apm_events() {
  local apm_url="${APM_URL:-http://apm-server:8200}" marker_index="radpa-demo-seed-state"
  local marker_response status apm_events now_us baseline_us
  for _ in {1..30}; do
    if curl --silent --fail "$apm_url/" >/dev/null; then break; fi
    sleep 2
  done
  if ! curl --silent --fail "$apm_url/" >/dev/null; then
    echo "APM Server did not become ready at $apm_url" >&2
    exit 1
  fi
  if curl --silent --fail "$elastic/$marker_index/_doc/apm-events" >/dev/null; then
    echo "APM demo events already seeded; leaving them unchanged."
    return
  fi
  now_us=$(date -u +%s%6N)
  baseline_us=$((now_us - 240000000))
  apm_events=$(cat <<EOF_APM
{"metadata":{"service":{"name":"invoice","environment":"demo","version":"demo-1.0.0","agent":{"name":"java","version":"1.0.0"},"language":{"name":"java","version":"21"}},"process":{"pid":1,"title":"radpa-demo"}}}
{"transaction":{"id":"0000000000000042","trace_id":"00000000000000000000000000000042","name":"POST /invoices","type":"request","duration":1675,"sampled":true,"result":"HTTP 5xx","span_count":{"started":1,"dropped":0}},"timestamp":$now_us,"outcome":"failure","context":{"request":{"method":"POST","url":{"pathname":"/invoices"}},"response":{"status_code":500}}}
{"span":{"id":"0000000000000043","name":"INSERT invoices","type":"db","subtype":"mysql","action":"query","duration":1620,"transaction_id":"0000000000000042","parent_id":"0000000000000042","trace_id":"00000000000000000000000000000042","timestamp":$now_us}}
{"metricset":{"samples":{"system.cpu.total.pct":{"value":0.14},"system.memory.actual.used.bytes":{"value":536870912},"jvm.memory.heap.used":{"value":536870912}},"tags":{"environment":"demo","host":"invoice-demo-node-1"}},"timestamp":$baseline_us}
{"metricset":{"samples":{"system.cpu.total.pct":{"value":0.91},"system.memory.actual.used.bytes":{"value":1503238553},"jvm.memory.heap.used":{"value":1610612736}},"tags":{"environment":"demo","host":"invoice-demo-node-1"}},"timestamp":$now_us}
EOF_APM
)
  status=$(curl --silent --show-error --output /tmp/apm-intake-response --write-out '%{http_code}' \
    -X POST "$apm_url/intake/v2/events" -H 'Content-Type: application/x-ndjson' \
    --data-binary "$apm_events"$'\n')
  if [[ "$status" != 202 ]]; then
    cat /tmp/apm-intake-response >&2
    echo "APM Server rejected demo events (HTTP $status)." >&2
    exit 1
  fi
  curl --silent --show-error --fail-with-body -X PUT "$elastic/$marker_index/_doc/apm-events?refresh=wait_for" \
    -H 'Content-Type: application/json' --data-binary \
    '{"synthetic":true,"seed":"apm-events","traceId":"00000000000000000000000000000042"}' >/dev/null
  echo "Sent synthetic transaction, span, and application metric events through the APM intake API."
}

seed_bulk "$logs_index" "$logs"
seed_bulk "$traces_index" "$traces"
seed_bulk "$metrics_index" "$metrics"
seed_apm_events
echo "Seeded synthetic logs, traces, and metrics for Request ID radpa-demo-42."
