# دموی ردپا

1. در داشبورد ردپا، یکی از تیکت‌های ساختگی محلی را باز کنید و قدم بعدی و شواهد پرونده را نشان دهید.
2. در **میز تیکت‌ها** یک تیکت Jira را باز کنید و شرح و پاسخ درخواست‌کننده را نشان دهید.
3. **باز کردن در جیرا** را بزنید. پس از ویرایش تیکت آزمایشی در Jira، از دکمهٔ **به‌روزرسانی از جیرا** در همان پرونده استفاده کنید.

[تنظیم اتصال آزمایشی](README.md)

## Local Elasticsearch and internal Jira comment

Run `scripts/seed-elastic-demo.sh` against the existing local Elasticsearch on
port 9200. In Kibana Discover, use a data view for `radpa-demo-error-logs` with
`@timestamp` as its time field. Search for `requestID: "radpa-demo-42"`.

Start Radpa with `RADPA_ELASTIC_URL=http://127.0.0.1:9200` and set
`RADPA_JSM_URL` to the Jira Service Management base URL. Set `JIRA_EMAIL` and
`JIRA_API_TOKEN` to the credentials of a Jira agent with permission to view
the request and add internal comments. If Jira uses Radpa’s default port,
set `RADPA_PORT` to a free port, such as `8782`.

Create a test request in Jira Service Management with this line in its
description:

```text
Request ID: radpa-demo-42
```

Sign in to Radpa as a Jira publisher or system administrator. After intake
imports the request, open it in «میز تیکت‌ها», select «لاگ خطا», and click
«جست‌وجو و ثبت کامنت داخلی» in manual mode. The summary should show the invoice-number
uniqueness error. Verify that the comment appears as internal in Jira and that
a second run reports the same comment ID.

The search uses exact keyword matches on `requestID` and `log.level`. The
demo mapping provides a ticket-safe `error.summary` field. Set
`RADPA_ELASTIC_INDEX` to another index only if it uses that field contract and
its summaries are approved for support tickets.
