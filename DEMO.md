# دموی داوری ردپا

**سناریو** — گزارش ساختگی «خطا هنگام ذخیرهٔ فاکتور فروش» با شرح «خطا رخ می‌دهد.»

1. در ردپا وارد شوید و داشبورد را نشان دهید. از منوی **بازبینی جیرا** وارد **آزمون پاسخ OpenAI** شوید.
2. دکمهٔ **تولید پیش‌نویس از سوابق** را بزنید. تعداد پرونده‌های خوانده‌شده، تعداد سوابق مشابه و سؤال نوشته‌شده توسط مدل را نشان دهید. این نمایش داخل ردپا انجام می‌شود.
3. توضیح دهید که فایل خام و مکاتبات سابقه روی سیستم محلی می‌مانند. مدل تنها دسته‌های اطلاعات لازم و شمارششان را می‌بیند و از آن‌ها سؤال جدید می‌نویسد. وقتی الگوی مرتبط پیدا نشود، ردپا سؤال حدسی ارسال نمی‌کند.
4. برای نمایش حالت متصل Jira، یک تیکت **کاملاً ساختگی** با همین عنوان و شرح در پروژهٔ `RADPA` و برچسب‌های `radpa-test`، `radpa-sanitized` و `radpa-auto` بسازید. پس از ثبت اولین کامنت، چند دور دیگر صبر کنید و ثابت ماندن تعداد کامنت‌ها را نشان دهید.

**پیش‌نیاز اجرا** — Java 21، چهار رمز نقش‌های دمو، و `OPENAI_API_KEY`. برای مرحلهٔ چهار، حساب Jira و `RADPA_JIRA_AUTO_COMMENT=true` را هم در محیط اجرا تنظیم کنید. اگر ردپا از پوشهٔ پروژه اجرا نمی‌شود، مسیر کامل فایل HTML را در `RADPA_JIRA_HISTORY_FILE` قرار دهید.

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
«بازبینی جیرا», enter the test issue key in «بررسی لاگ تیکت», and select
«جست‌وجو و ثبت کامنت داخلی». The summary should show the invoice-number
uniqueness error. Verify that the comment appears as internal in Jira and that
a second run reports the same comment ID.

The search uses exact keyword matches on `requestID` and `log.level`. The
demo mapping provides a ticket-safe `error.summary` field. Set
`RADPA_ELASTIC_INDEX` to another index only if it uses that field contract and
its summaries are approved for support tickets.
