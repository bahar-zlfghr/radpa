# دموی ردپا

1. در داشبورد ردپا، یکی از تیکت‌های ساختگی محلی را باز کنید و قدم بعدی و شواهد پرونده را نشان دهید.
2. با حساب خواندنی Jira، تیکت آزمایشی را از **میز تیکت‌ها** باز کنید و شرح و پاسخ درخواست‌کننده را ببینید.
3. **باز کردن در جیرا** را بزنید. پس از ویرایش تیکت آزمایشی در Jira، از **به‌روزرسانی از جیرا** در همان پرونده استفاده کنید.

[تنظیم اتصال آزمایشی](README.md)

## Kibana data

The local Compose stack does not create or import Elasticsearch documents. Kibana
will show data only after an authorized log, trace, or metric source sends it to
the configured Elasticsearch or APM endpoints. Configure the matching index
patterns in `.env`; an empty Discover view is expected when no source is sending
data. Jira and Oracle are external to this stack; the existing VirtualBox setup
remains separate.

## Jira ticket intake and evidence capture

For a dedicated Jira Service Management test project, configure
`RADPA_JIRA_BASE_URL`, `RADPA_JIRA_JQL`, `RADPA_JIRA_USERNAME`, `JIRA_API_TOKEN`,
`RADPA_JSM_URL`, and `JIRA_EMAIL` in the local `.env`. Use the same Jira site
for `RADPA_JIRA_BASE_URL` and `RADPA_JSM_URL`. Set
`RADPA_JIRA_INTAKE_ENABLED=true` to import tickets into **میز تیکت‌ها**;
`RADPA_JIRA_LOG_AUTOMATIC` defaults to `false`, so evidence is published only
when a Jira publisher presses the button. The Jira agent needs permission to
read requests, upload attachments, and add internal comments.

Use an authorized Jira request whose correlation ID already exists in the configured
Elastic data source; Radpa does not generate sample log or trace data:

```text
Request ID: <existing-request-id>
```

A `Trace ID: <id>` also works. If neither ID is available, provide all three
fields for the bounded fallback search:

```text
Service: <existing-service>
Environment: <existing-environment>
Occurred At: <timestamp-of-existing-event>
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

### Jira Software demo and service failure alerts

Run `python3 scripts/run-jira-evidence-batch.py --issue RADPA-34 --preview` to analyze the issue and save the matched evidence to a private local JSON file. For a JSM request, use `--execute` to publish an internal note and attachment. For a Software project, configure RADPA_SOFTWARE_PROJECT with its project key and RADPA_SOFTWARE_COMMENT_ROLE with a Jira project role. The same command posts matched logs as a role-restricted comment. Set RADPA_KIBANA_PUBLIC_URL to a browser-accessible Kibana URL for failure-alert links.

Start the optional monitor with `docker compose -f compose.yaml -f compose.rate-monitor.yaml up -d rate-monitor`. Every minute it checks the last 15 minutes of APM transaction outcomes, grouped by service, operation and environment. At least 20 known outcomes and a failure fraction of 10% trigger a development Task in RADPA. Error-only logs cannot supply the denominator. The worker stores creation receipts in the rate-state volume. If a create response was lost, check Jira for the printed label before clearing a pending receipt. Stop with `docker compose -f compose.yaml -f compose.rate-monitor.yaml stop rate-monitor`.

### Recurring Jira support tickets

Start the recurring-ticket worker with `docker compose -f compose.yaml -f compose.rate-monitor.yaml up -d recurring-monitor`. It scans the last 90 days every minute. Three Bug, Story or Task reports with similar normalized titles create a development Task with clickable source links. Each pair needs three shared meaningful words and at least 65% Jaccard similarity. Automation-generated tasks are excluded. Later matches extend the existing task. The recurring-state volume stores creation receipts. After an ambiguous create timeout, check Jira for the printed fingerprint before manually reconciling a pending receipt.
