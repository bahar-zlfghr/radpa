# دموی ردپا

1. در داشبورد ردپا، یکی از تیکت‌های ساختگی محلی را باز کنید و قدم بعدی و شواهد پرونده را نشان دهید.
2. با حساب خواندنی Jira، تب **تیکت‌های جیرا** را باز کنید و یک تیکت آزمایشی دارای شرح و کامنت را انتخاب کنید.
3. **مشاهده در جیرا** را بزنید و صفحهٔ همان تیکت را در تب جدید نشان دهید. پس از ویرایش تیکت آزمایشی در Jira، با تازه‌سازی فهرست و باز کردن دوبارهٔ تیکت، دادهٔ به‌روز را نشان دهید.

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

Sign in to Radpa as a Jira publisher or system administrator. Open
«تیکت‌های جیرا», enter the test issue key in «بررسی لاگ تیکت», and select
«جست‌وجو و ثبت کامنت داخلی». The summary should show the invoice-number
uniqueness error. Verify that the comment appears as internal in Jira and that
a second run reports the same comment ID.

The search uses exact keyword matches on `requestID` and `log.level`. The
demo mapping provides a ticket-safe `error.summary` field. Set
`RADPA_ELASTIC_INDEX` to another index only if it uses that field contract and
its summaries are approved for support tickets.
