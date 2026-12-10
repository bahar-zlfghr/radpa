# دموی ردپا

1. در داشبورد ردپا، یکی از تیکت‌های ساختگی محلی را باز کنید و قدم بعدی و شواهد پرونده را نشان دهید.
2. با حساب خواندنی Jira، تیکت آزمایشی را از **میز تیکت‌ها** باز کنید و شرح و پاسخ درخواست‌کننده را ببینید.
3. **باز کردن در جیرا** را بزنید. پس از ویرایش تیکت آزمایشی در Jira، از **به‌روزرسانی از جیرا** در همان پرونده استفاده کنید.

[تنظیم اتصال آزمایشی](README.md)

## Local synthetic Elasticsearch data

`docker compose up --build -d` starts Radpa, Elasticsearch, Kibana, APM Server,
and GitLab, then seeds deterministic synthetic logs, traces, and metrics. The
seed uses stable demo document IDs, so rerunning it updates only the same
`radpa-demo-*` records and does not delete other data. To reseed an already
running local stack, run `scripts/seed-elastic-demo.sh`.

Open Kibana at `http://127.0.0.1:5601`. In Discover, create data views for
`radpa-demo-error-logs`, `radpa-demo-traces`, and `radpa-demo-metrics`, each
using `@timestamp` as its time field. Search logs and traces for
`requestID: "radpa-demo-42"` or `request.id: "radpa-demo-42"`; search metrics
for `service.name: invoice and service.environment: demo`.

The matching synthetic request has a duplicate invoice-number error, a
transaction and database span, and a CPU/memory baseline followed by a spike.
An unrelated synthetic payments timeout is included to see how correlation
filters exclude noise. These records are for UI and query-shape demos only; they
do not represent production behavior or validate the root-cause analysis.

For Radpa running inside this Compose stack, the Elastic URLs and demo indexes
are already configured. Jira and Oracle are external to this stack; the existing
VirtualBox setup remains separate. Do not point the Jira integration at a
production project.

## Jira ticket intake and evidence capture

For a dedicated Jira Service Management test project, configure
`RADPA_JIRA_BASE_URL`, `RADPA_JIRA_JQL`, `RADPA_JIRA_USERNAME`, `JIRA_API_TOKEN`,
`RADPA_JSM_URL`, and `JIRA_EMAIL` in the local `.env`. Use the same Jira site
for `RADPA_JIRA_BASE_URL` and `RADPA_JSM_URL`. Set
`RADPA_JIRA_INTAKE_ENABLED=true` to import tickets into **میز تیکت‌ها**;
`RADPA_JIRA_LOG_AUTOMATIC` defaults to `false`, so evidence is published only
when a Jira publisher presses the button. The Jira agent needs permission to
read requests, upload attachments, and add internal comments.

Create a test request with one correlation ID in its description:

```text
Request ID: radpa-demo-42
```

A `Trace ID: <id>` also works. If neither ID is available, provide all three
fields for the bounded fallback search:

```text
Service: invoice
Environment: test
Occurred At: 2026-12-09T12:00:00Z
```

After intake imports the request, sign in to Radpa as a Jira publisher or
system administrator, open the request in **میز تیکت‌ها**, select **لاگ خطا**,
and press **جست‌وجو و ثبت کامنت داخلی**. The search uses the correlation ID
without a time filter so retained logs are still found when support opens a
ticket later. The fallback uses the configured time window and rejects
ambiguous matches. The internal comment contains a short analysis and timeline;
the JSON attachment contains the full redacted logs, traces, and metrics. Verify
that Jira marks the comment internal and that a second run reports the same
comment ID without duplicating it.

The demo mapping makes `requestID` an exact keyword. The integration also
checks `request.id`, `http.request.id`, `trace.id`, and `requestID`. It fails
instead of publishing a partial snapshot when a result exceeds the query cap,
comment limit, or attachment limit. The default eligible Jira statuses are
`Open`, `New`, and `To Do`.
