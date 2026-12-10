# API ردپا

نشانی پیش‌فرض [API محلی ردپا](http://127.0.0.1:8781/api) است.

همهٔ درخواست‌های تغییر هدر `X-Radpa-Client: mvp` می‌خواهند و بدنه به‌جز ورود فایل JSON است. به‌جز بررسی سلامت و مسیرهای نشست، درخواست‌ها به کوکی نشست نیاز دارند. برای گرفتن کوکی، `username` و `password` را به مسیر ورود بفرستید و همان کوکی را برای درخواست‌های بعدی نگه دارید.

| روش | مسیر | کاربرد |
|---|---|---|
| GET | /state | تیکت‌ها، دانش، تنظیمات و زمان سرور |
| GET | /health | وضعیت اجرا و نسخه عمده Java |
| GET | /session/status | وضعیت تنظیم رمز و نشست جاری |
| POST | /session/login | ایجاد نشست تحلیلگر |
| POST | /session/logout | پایان نشست |
| POST | /tickets | ثبت و بررسی اولیه تیکت |
| POST | /tickets/{id}/analyze | بررسی مستند یا پیشنهاد جداگانه بعد از شروع انسانی |
| POST | /tickets/{id}/start | شروع رسیدگی انسانی |
| POST | /tickets/{id}/handover | تحویل دستی به پشتیبان |
| POST | /tickets/{id}/reply | ثبت پاسخ و بررسی مجدد |
| POST | /tickets/{id}/resolve | ثبت نتیجه کارشناس و دانش |
| PUT | /settings | تنظیم مهلت انتظار |
| POST | /demo/advance | جلو بردن زمان نمونه |
| POST | /demo/reset | بازنشانی داده‌های دیتابیس نمونه |

## نمونه بدنه‌ها

ثبت تیکت:

```json
{"title":"خطای ثبت پیش‌نویس بیمه‌نامه","description":"ثبت پیش‌نویس صدور با خطا متوقف می‌شود.","module":"صدور","urgent":false}
```

ثبت تیکت پاسخ 201 با id و state می‌دهد. عملیات‌های تیکت state تازه برمی‌گردانند. version هر تیکت را از آخرین state بگیرید و در هر فرمان بفرستید:

```json
{"version":0}
```

پاسخ درخواست‌کننده:

```json
{"version":1,"text":"اطلاعات نمونه تکمیل شد.","fields":{"username":"demo-user","step":"ثبت پیش‌نویس"}}
```

نتیجه رسیدگی، فقط پس از start:

```json
{"version":3,"cause":"علت ثبت‌شده توسط کارشناس","solution":"اقدام انجام‌شده و نتیجه واقعی","requirements":["username","step"],"route":"support"}
```

شناسه اطلاعات مجاز: username، step، occurredAt، expected، actual. route یکی از support و technical است و به معنای انتقال خودکار به پشتیبانی فنی نیست.

تنظیمات:

```json
{"waitMinutes":30}
```

خطاها شامل message فارسی‌اند. 400 ورودی نامعتبر یا عملیات نامجاز، 403 نبود هدر رابط، 404 نبود تیکت/عملیات، 409 نسخه قدیمی و 500 خطای داخلی است. پس از 409 داده‌ها را دوباره بخوانید؛ تغییر قدیمی را کورکورانه تکرار نکنید.

## بازبینی و ارزیابی

- POST /knowledge/{id}/review: نسخه، عنوان، شرح الگو، حوزه، نام بازبین، شرایط کاربرد، matchTerms، requirements، fieldEvidence، شاهد اصلی، راهکار اختیاری و مسیر پیشنهادی. نسخه تأییدشده مستقلی می‌سازد.
- POST /knowledge/{id}/revoke با version: لغو اختیار استفاده خودکار در بررسی‌های بعدی.
- POST /evaluations با label و cases: اجرای یک تا پنجاه مورد و ثبت گزارش. هر مورد شامل title، description، module، urgent، fields، heldOutSourceId اختیاری، allowSynthetic (پیش‌فرض false)، expectedQuestions و expectedPhase است.
- GET /evaluations: گزارش‌های ثبت‌شده.
- GET /ai/status: وضعیت اتصال مدل را بدون نمایش کلید و بدون فراخوانی OpenAI نشان می‌دهد.
- POST /ai/demo: با یک تیکت ساختگی و سوابق مرتبط از مدل پیش‌نویس می‌گیرد و آن را در پاسخ نشان می‌دهد.

اطلاعات sample (نمونه رخداد) و errorId (شناسه خطا) نیز به برچسب‌های مجاز اضافه شده‌اند. بازنشانی محیط، گزارش ارزیابی قبلی را حذف نمی‌کند؛ اثرانگشت دانش و جزئیات خروجی برای مقایسه حفظ می‌شوند.


## نمایش خواندنی Jira

مسیرهای Jira برای مدیر سیستم و ناشر Jira فعال‌اند و پاسخ‌ها با `Cache-Control: no-store` برمی‌گردند.

| مسیر | پاسخ |
|---|---|
| `GET /api/integrations/jira/status` | وضعیت پیکربندی خواندن و ثبت لاگ و شیوهٔ ثبت. با `?verify=true` خواندن از Jira نیز بررسی می‌شود. |
| `GET /api/integrations/jira/issues` | `issues` شامل `key`، `title` و `status` است. در صورت وجود صفحهٔ بعد، `nextCursor` را در پارامتر `cursor` بفرستید. |
| `GET /api/integrations/jira/issues/{key}` | `summary`، شرح، کامنت‌ها، شمار و وضعیت دسترسی آن‌ها و `browseUrl`. |

اتصال تنظیم‌نشده یا محدودیت نرخ Jira با 503 گزارش می‌شود. تیکت ناموجود با 404 و خطای ارتباط یا احراز هویت بالادستی با 502 گزارش می‌شود.

ثبت دستی خلاصهٔ Elasticsearch از میز با `POST /api/tickets/{id}/jira-log`، شناسهٔ محلی پرونده و مجوز مدیر سیستم یا ناشر Jira انجام می‌شود. `POST /api/integrations/jira/log-comment` با بدنهٔ `{"issueKey":"DEMO-42"}` مسیر سازگاری برای کاربران قبلی API است. هر دو مسیر در حالت دستی فعال‌اند. [راهنمای دمو](DEMO.md)
