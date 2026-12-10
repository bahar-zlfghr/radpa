# دموی ردپا

1. در داشبورد ردپا، یکی از تیکت‌های ساختگی محلی را باز کنید و قدم بعدی و شواهد پرونده را نشان دهید.
2. با حساب خواندنی Jira، تب **تیکت‌های جیرا** را باز کنید و یک تیکت آزمایشی دارای شرح و کامنت را انتخاب کنید.
3. **مشاهده در جیرا** را بزنید و صفحهٔ همان تیکت را در تب جدید نشان دهید. پس از ویرایش تیکت آزمایشی در Jira، با تازه‌سازی فهرست و باز کردن دوبارهٔ تیکت، دادهٔ به‌روز را نشان دهید.

[تنظیم اتصال آزمایشی](README.md)

## Local synthetic Elasticsearch data

`docker compose up --build -d` starts Radpa, Elasticsearch, Kibana, and GitLab,
then seeds deterministic synthetic logs, traces, and metrics. The seed uses
stable demo document IDs, so rerunning it updates only the same `radpa-demo-*`
records and does not delete other data.
To reseed an already running local stack, run `scripts/seed-elastic-demo.sh`.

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

For Radpa running inside this Compose stack, the Elastic URLs and three demo
indexes are already configured. Jira and Oracle are external to this stack;
the existing VirtualBox setup remains separate. Radpa does not poll Jira or
capture evidence automatically. A real Jira-to-Elastic test needs a dedicated
test Jira project and explicit connection settings; do not point it at a
production Jira project.

For a JSM test project, set `RADPA_JSM_URL`, `JIRA_EMAIL`, and
`JIRA_API_TOKEN` in the local run configuration. The Jira account needs
permission to read the test request, upload its evidence attachment, and add an
internal comment. Evidence is queried and posted only when the support user
presses the Jira evidence button. For Radpa run from the host, set
`RADPA_ELASTIC_URL=http://127.0.0.1:9200` and the three demo index variables.

Create a test request in Jira Service Management with a correlation ID in the
description:

```text
Request ID: radpa-demo-42
```

`Trace ID: <id>` works as well. If the ticket has neither ID, provide all three
fields so the search can use an unambiguous time fallback:

```text
Service: invoice
Environment: test
Occurred At: 2026-12-09T12:00:00Z
```

Sign in to Radpa as a Jira publisher or system administrator. Open
«تیکت‌های جیرا», enter the test issue key in «بررسی لاگ تیکت», and select
«جست‌وجو و ثبت کامنت داخلی». It searches only after the button is pressed.
For a request or trace ID, it searches across the retained index without a time
filter; for fallback matching, it uses the configured time window and rejects
ambiguous matches. The internal Jira comment contains a summary and the full
redacted evidence is attached as JSON. Verify that it is internal in Jira and
that a second run reports the same comment ID without duplicating the comment.

The demo mapping makes `requestID` an exact keyword. The integration also
checks the common `request.id`, `http.request.id`, `trace.id`, and `requestID`
fields. It fails instead of publishing a partial snapshot when a result would
exceed the 10,000-record query cap, the comment limit, or the attachment limit.
The default allowed Jira statuses are `Open`, `New`, and `To Do`.
