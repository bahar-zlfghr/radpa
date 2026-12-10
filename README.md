# ردپا

پروژهٔ مشترک تیم echo برای تکمیل MVP پشتیبانی، بر پایهٔ کد و طراحی نمونهٔ `radpa-spring`. رابط فارسی و راست‌چین مستقیماً از همان نمونه آمده است و نشان، فونت و رنگ‌های برند ریتون را دارد.

## نسخه و اجرای Codespaces

صفحهٔ ورود و نوار کناری نسخه، شناسهٔ commit و زمان ساخت بسته را نمایش می‌دهند. در Codespaces، راه‌انداز هر بار شروع یا resume آخرین `origin/master` را در worktree جداگانه می‌سازد و همراه Elasticsearch و Kibana اجرا می‌کند. جزئیات حساب‌های دمو، پورت‌ها و محدودیت خواب Codespaces در [راهنمای Codespaces](.devcontainer/README.md) آمده است.

## اجرا و توسعه

به JDK 21 نیاز دارید. در IntelliJ کلاس `RadpaApplication` را به‌عنوان پیکربندی اجرا انتخاب کنید و پوشهٔ `radpa` را در Working directory بگذارید.

از فایل `.env.example` یک کپی با نام `.env` بسازید، مقادیر اتصال را در آن تنظیم کنید و در **Run → Edit Configurations → Environment variables** مسیر فایل `.env` را انتخاب کنید. فایل `.env` در Git نادیده گرفته می‌شود.

### اجرای دمو با Docker Compose

در ریشهٔ مخزن اجرا کنید:

```bash
docker compose up --build -d
```

این دستور Radpa، Elasticsearch، Kibana، APM Server و GitLab را بالا می‌آورد. هیچ لاگ، تریس، متریک یا خروجی CSV به Elasticsearch وارد نمی‌شود؛ Kibana تا زمانی که یک منبع واقعی داده ارسال کند خالی می‌ماند. Jira و Oracle در این Compose نیستند؛ Radpa برای Jira وب از تنظیمات `.env` استفاده می‌کند. پورت‌ها فقط روی loopback سیستم میزبان منتشر می‌شوند. این رمزها فقط برای اجرای محلی هستند؛ پیش از هر نوع انتشار باید تغییر کنند.

| سرویس | نشانی | ورود دمو |
|---|---|---|
| Radpa | <http://127.0.0.1:8781> | `sysadmin` / `sysadmin-demo-only` |
| Elasticsearch | <http://127.0.0.1:9200> | بدون ورود در محیط محلی |
| Kibana | <http://127.0.0.1:5601> | بدون ورود در محیط محلی |
| APM Server intake | <http://127.0.0.1:8200> | ارسال آزمایشی به `/intake/v2/events` |
| GitLab | <http://127.0.0.1:8929> | رمز اولیه را از volume کانتینر بگیرید |

چهار حساب دمو با چهار نقش اولیه ساخته می‌شود: `sysadmin` / `sysadmin-demo-only` برای مدیر سیستم، `operator` / `operator-demo-only` برای اپراتور، `reviewer` / `reviewer-demo-only` برای بازبین دانش، و `publisher` / `publisher-demo-only` برای ناشر Jira. مدیر می‌تواند نقش‌های بیشتری با ترکیب دلخواه مجوزهای شناخته‌شده بسازد و به هر کاربر چند نقش بدهد. این کاربران نمونه فقط در دیتابیس خالی ساخته می‌شوند؛ تغییر متغیر رمز، رمز حساب موجود را عوض نمی‌کند. در صفحهٔ GitLab، رمز اولیهٔ مدیر را بلافاصله پس از نصب با `docker compose exec gitlab grep 'Password:' /etc/gitlab/initial_root_password` بخوانید؛ GitLab فایل رمز اولیه را پس از نخستین راه‌اندازی مجددی که از ۲۴ ساعت گذشته باشد حذف می‌کند. داده‌ها در volumeهای Docker نگه‌داری می‌شوند. `docker compose down` سرویس‌ها را متوقف می‌کند و داده‌ها را نگه می‌دارد؛ `docker compose down -v` volumeها و داده‌ها را حذف می‌کند.

برای اجرای smoke test محلی، پس از بالا آمدن سرویس‌ها `./scripts/smoke-test.sh` را اجرا کنید. چک‌لیست دستی نقش‌ها و جریان Jira/Kibana در [راهنمای تستر](TESTING.md) است.

### حساب‌های محلی

در حالت محلی، ردپا هنگام راه‌اندازی حساب‌های اختیاری را از تنظیمات چهار نقش در بخش radpa.auth می‌سازد. برای ساخت حساب پیش‌فرض sysadmin، متغیر RADPA_SYSTEM_ADMIN_PASSWORD را تنظیم کنید. اگر حساب از قبل ساخته شده باشد، همان رمز قبلی معتبر است.

دارندهٔ مجوز `USERS_MANAGE` می‌تواند از منوی **مدیریت دسترسی** حساب محلی بسازد و نقش‌های کاربران را تغییر دهد. دارندهٔ `ROLES_MANAGE` می‌تواند نقش جدید بسازد و مجوزهای نقش‌های قابل ویرایش را تغییر دهد. نقش اولیهٔ `SYSTEM_ADMIN` برای جلوگیری از قطع کامل دسترسی مدیریت، قابل ویرایش نیست. نقش‌های هر کاربر و مجوزهای هر نقش در دیتابیس نگه‌داری می‌شوند و تغییر آن‌ها در درخواست بعدی اعمال می‌شود. حساب‌ها و هش رمزهای محلی نیز در SQLite نگه‌داری می‌شوند.

### ورود سازمانی

حالت دمو از `local` استفاده می‌کند. در استقرار سازمانی `RADPA_AUTH_MODE=oidc` بگذارید و client ثبت‌شدهٔ `company` را با `SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_COMPANY_CLIENT_ID`، `...CLIENT_SECRET`، `...SCOPE=openid,profile` و `SPRING_SECURITY_OAUTH2_CLIENT_PROVIDER_COMPANY_ISSUER_URI` تنظیم کنید. claim گروه‌ها و نام گروه‌های اولیه از `RADPA_OIDC_GROUPS_CLAIM` و متغیرهای `RADPA_OIDC_GROUP_*` می‌آیند. IdP هویت کاربر را تأیید می‌کند؛ ردپا حساب سازمانی را در نخستین ورود با نقش‌های متناظر گروه‌ها ثبت می‌کند و پس از آن نقش‌ها و مجوزها را از دیتابیس خود می‌خواند. در حالت سازمانی، ساخت حساب با رمز محلی غیرفعال است، اما مدیر دارای مجوز می‌تواند نقش‌های کاربران و مجوزهای نقش‌ها را در پنل ردپا مدیریت کند. ورود سازمانی واقعی باید با claimها و تنظیمات IdP همان محیط آزموده شود.

برای اجرای فقط Radpa و اتصال به سرویس‌های از قبل موجود شرکت، `.env.company.example` را به `.env.company` کپی کنید، مقدارهای واقعی را در فایل محلی با دسترسی محدود بگذارید، سپس `docker compose --env-file .env.company -f compose.external.yaml up --build -d` را اجرا کنید. این Compose هیچ Elasticsearch، Kibana، Jira یا دیتابیس خارجی ایجاد نمی‌کند و فقط خود Radpa را اجرا می‌کند. برای برگشت، همان فرمان را با `down` اجرا کنید. پیش از اتصال واقعی، دسترسی‌های شبکه، OIDC redirect URI، مجوز read-only کلید Elasticsearch و JQL محدود به پروژه را با ادمین شرکت هماهنگ کنید. کامنت داخلی به Jira Service Management نیاز دارد؛ Jira Software به‌تنهایی این قابلیت را فراهم نمی‌کند.

میز کار در [آدرس محلی ردپا](http://127.0.0.1:8781/) باز می‌شود. اولین اجرا فقط دادهٔ ساختگی موجود در `seed.json` را در SQLite ثبت می‌کند. فایل پیش‌فرض `radpa.sqlite` در پوشهٔ اجرای برنامه ساخته می‌شود. فایل قبلی H2 در `data/` باقی می‌ماند و داده‌هایش خودکار منتقل نمی‌شوند. پیش‌نمایشِ بررسی رابط را می‌توان با دیتابیس موقت اجرا کرد:

```powershell
$env:RADPA_DB_URL = 'jdbc:sqlite:./target/radpa-preview.sqlite'
.\mvnw.cmd spring-boot:run
```

| بخش | مسیر |
|---|---|
| رابط و دارایی‌های برند | `src/main/resources/static/` |
| منطق تصمیم و گردش کار | `src/main/java/ir/riton/radpa/domain/` |
| سرویس‌ها و API | `src/main/java/ir/riton/radpa/application/` و `web/` |
| مهاجرت‌های پایگاه داده | `src/main/resources/db/sqlite/` |
| آزمون‌ها | `src/test/java/` |

## تمرین تحلیلگر

پس از ورود، در **داشبورد** تعداد تیکت‌ها را به تفکیک صف ببینید و «باز کردن اولین تیکت» را بزنید یا روی یکی از صف‌ها کلیک کنید. در **میز تیکت‌ها** می‌توانید عنوان یا کلید تیکت را جست‌وجو و وضعیت را فیلتر کنید. بالای پرونده، **قدم بعدی** نشان می‌دهد آیا باید بررسی را آغاز کنید، پاسخ بگیرید، یا پرونده را به پشتیبان تحویل دهید. تب شواهد، سابقهٔ پشتیبان سؤال را نمایش می‌دهد. در **دانش پشتیبانی**، منبع و شرایط کاربرد سابقه مشخص است. در **ارزیابی**، جواب مرجع را برای یک آزمون مستقل تعیین کنید و نتیجه را همراه با سؤال‌های اضافه یا جاافتاده ببینید. [روش و حدود ارزیابی](QUALITY.md)

## اتصال خواندنی به Jira

پرونده‌های Jira در **میز تیکت‌ها** باز می‌شوند. در **تنظیمات ← اتصال جیرا** مدیر سیستم می‌تواند وضعیت پیکربندی را ببیند و خواندن از Jira را بررسی کند.

برای اتصال Jira متغیرهای زیر را در **Run → Edit Configurations → Environment variables** یا در محیط اجرای سرور تعریف کنید. برای Cloud از نسخهٔ API `3` و برای Data Center با توکن شخصی از نسخهٔ `2` و حالت `bearer` استفاده کنید. اگر Jira در مسیری مثل `https://jira.example.test/support` نصب شده، مسیر نصب را در نشانی پایه وارد کنید.

| متغیر | کاربرد |
|---|---|
| `RADPA_JIRA_BASE_URL` | نشانی پایهٔ API با مسیر نصب در صورت وجود |
| `RADPA_JIRA_JQL` | فیلتر و ترتیب فهرست، الزامی برای فعال‌بودن اتصال |
| `RADPA_JIRA_API_VERSION` | `3` برای Cloud و `2` برای Data Center |
| `RADPA_JIRA_AUTH_MODE` | `basic` با نام کاربری و توکن، `bearer` با PAT، یا `none` برای محیط بدون احراز هویت |
| `RADPA_JIRA_USERNAME` | ایمیل Atlassian در حالت Basic برای Cloud. `JIRA_EMAIL` هم پشتیبانی می‌شود. |
| `JIRA_API_TOKEN` | توکن یا PAT از محیط اجرای سرور |
| `RADPA_JIRA_BROWSE_URL` | نشانی پایهٔ صفحات در صورت تفاوت با نشانی API |
| `RADPA_JIRA_PROVIDER` | شناسهٔ آداپتور، پیش‌فرض `atlassian` |

هر اجرای ردپا یک اتصال خواندنی فعال دارد. دسترسی نمایش تیکت و کامنت مطابق مجوز حساب تنظیم‌شده در Jira است. JQL فقط فهرست را محدود می‌کند. برای تنظیم دسترسی، مجوز دیدن پروژه‌ها و کامنت‌های همان حساب را در Jira تعیین کنید. [Jira Cloud REST API](https://developer.atlassian.com/cloud/jira/platform/rest/v3/api-group-issue-search/) · [Jira Data Center REST API](https://developer.atlassian.com/server/jira/platform/rest-apis/)

### دریافت خودکار تیکت در میز کار

`RADPA_JIRA_INTAKE_ENABLED=true` دریافت خودکار را از همان اتصال و JQL فعال می‌کند. در این حالت، **میز تیکت‌ها** پرونده‌های Jira را نشان می‌دهد و از همان‌جا می‌توان شرح، پاسخ‌های درخواست‌کننده، بررسی ردپا، پیشنهادها و رویدادهای رسیدگی را دید. برای آزمون با دادهٔ ساختگی، JQL را به `key = RADPA-9` محدود کنید. پایگاه دادهٔ دریافت را برای همان سایت Jira نگه دارید.

اگر IntelliJ متغیرها را مستقیماً از Run Configuration می‌گیرد، این گزینه را در همان تنظیمات اجرا وارد کنید یا `radpa.jira.intake-enabled=true` را در فایل محلی `config/application.properties` زیر پوشهٔ اجرای ردپا قرار دهید. تغییر تنظیمات با اجرای دوباره اعمال می‌شود.

وقتی برنامه روشن است، بررسی سمت سرور با فاصلهٔ پیش‌فرض ۱۰ ثانیه اجرا می‌شود. `RADPA_JIRA_INTAKE_DELAY_MS` این فاصله را تنظیم می‌کند. SQLite کلید و شناسهٔ Jira، شناسهٔ پاسخ‌های پردازش‌شده، اطلاعات استخراج‌شده، مراحل رسیدگی، شواهد، پیشنهادها و نتیجهٔ ثبت‌شدهٔ کارشناس را نگه می‌دارد. عنوان، شرح و متن پاسخ از Jira خوانده می‌شوند. مهاجرت SQLite کپی قبلی عنوان، شرح و پاسخ‌های Jira را از پرونده‌های موجود پاک می‌کند و شناسهٔ پاسخ‌ها و گردش کار را حفظ می‌کند. کامنت محدود وارد پردازش نمی‌شود و برای پروژهٔ خدماتی پرچم عمومی باید صریح باشد. دریافت از Jira فقط خواندنی است؛ پیام و انتقال خودکار فقط با فعال‌سازی مستقل و سیاست کارشناس اجرا می‌شوند.

شناسهٔ وضعیت‌های شروع یا ادامهٔ رسیدگی انسانی را در `RADPA_JIRA_INTAKE_HUMAN_STATUS_IDS` با ویرگول جدا کنید. برای گردش کار آزمایشی RADPA این مقدار `3,10004` است. پرونده‌ای که نخستین بار در دستهٔ Done دیده شود وارد میز نمی‌شود. رسیدن پروندهٔ واردشده به این دسته، مداخلهٔ خودکار محلی را متوقف می‌کند. نتیجهٔ رسیدگی همچنان در میز کار ثبت می‌شود.

### افزودن آداپتور سفارشی

برای Jira با قرارداد متفاوت، یک Spring Bean پیاده‌کنندهٔ `JiraReader` اضافه کنید. آداپتور شناسهٔ یکتا، وضعیت تنظیمات، صفحه‌ای از خلاصه‌ها با نشانگر صفحهٔ بعد و نمای خواندنی تیکت را برمی‌گرداند. با `RADPA_JIRA_PROVIDER` شناسهٔ آن را انتخاب کنید. تنظیمات ویژهٔ نمونه در خود آداپتور تعریف می‌شوند. رابط کاربری و دیتابیس به API اختصاصی Jira وابسته نیستند.

### بررسی تیکت‌های مشابه در Jira Cloud

برای فعال شدن این بخش از «بررسی با ردپا»، یک برنامهٔ OAuth 2.0 (3LO) در Atlassian برای همان سایت Jira تنظیم کنید. callback ثبت‌شده باید نشانی ردپا با مسیر `/jira-review/callback` باشد. برای استقرار از HTTPS استفاده کنید و برای اجرای محلی می‌توانید callback روی `http://localhost` یا `http://127.0.0.1` ثبت کنید. دسترسی‌های برنامه `read:jira-work`، `write:jira-work`، `read:servicedesk-request` و `write:servicedesk-request` هستند. پس از افزودن دسترسی نوشتن Jira، دوباره حساب کارشناس را متصل کنید.

| متغیر | کاربرد |
|---|---|
| `RADPA_JIRA_REVIEW_CLIENT_ID` و `RADPA_JIRA_REVIEW_CLIENT_SECRET` | شناسه و کلید برنامهٔ OAuth در محیط اجرای سرور |
| `RADPA_JIRA_REVIEW_CALLBACK` و `RADPA_JIRA_REVIEW_CLOUD_ID` | نشانی کامل callback و شناسهٔ Cloud سایت `RADPA_JIRA_BASE_URL` |
| `RADPA_JIRA_REVIEW_STATUSES` | نام‌ها یا شناسه‌های متناظر وضعیت‌های «تحویل به مشتری» و «بسته شده» با جداکنندهٔ ویرگول |
| `RADPA_JIRA_REVIEW_ACKNOWLEDGEMENT_STATUS` | نام یا شناسهٔ وضعیت مقصد بعد از پیام «در دست بررسی» |
| `RADPA_JIRA_REVIEW_CLARIFICATION_STATUS` | نام یا شناسهٔ وضعیت مقصد بعد از پیام «درخواست تکمیل اطلاعات» |

هر کارشناس می‌تواند قالب و روش ارسال دو پیام را از بخش تحلیل پرونده تنظیم کند. پیش‌فرض «با تأیید کارشناس» است. ارسال خودکار با اجرای بررسی ردپا شروع می‌شود. در صورت خطای تغییر وضعیت، از دکمهٔ «تلاش مجدد برای تغییر وضعیت» استفاده کنید.

در «تنظیمات اعلان ایمیلی Jira» در میز تیکت‌ها، هر کارشناس می‌تواند ایمیل مقصد، عنوان و متن اعلان و فیلترهای اولویت، نوع، محصول، پروژه و مشتری را تعیین کند. همهٔ فیلترهای انتخابی باید تطبیق داشته باشند. ردپا هنگام دریافت تیکت‌هایی که پس از ذخیرهٔ تنظیمات در Jira ایجاد شده‌اند، برای هر کارشناس حداکثر یک ایمیل ثبت می‌کند. ارسال پیش‌فرض برای هر کارشناس خاموش است.

برای ارسال ایمیل، `RADPA_JIRA_NOTIFICATION_FROM` و `RADPA_SMTP_HOST` را در محیط اجرا مقدار بدهید. پورت پیش‌فرض `587` است و SMTP Auth و STARTTLS پیش‌فرض فعال‌اند. نام کاربری و رمز SMTP از `RADPA_SMTP_USERNAME` و `RADPA_SMTP_PASSWORD` خوانده می‌شوند.
| `RADPA_OPENAI_ENABLED` و `OPENAI_API_KEY` | فعال کردن تحلیل و تنظیم کلید مدل. شرح و کامنت‌های قابل مشاهده برای بررسی به مدل فرستاده می‌شوند. |

اولین بار کارشناس حساب Jira خود را متصل می‌کند. ردپا با مجوز همان حساب در پروژه‌ها جست‌وجو می‌کند، پیش‌نویس پیگیری و حداکثر سه مشابه را پیشنهاد می‌دهد و یافته‌ها را در درخواست Jira Service Management به‌صورت کامنت داخلی ثبت می‌کند. در تیکت‌های Jira خارج از Service Management، نتیجه در میز نمایش داده می‌شود و رابط وضعیت ثبت کامنت داخلی را اعلام می‌کند. دریافت خودکار تیکت‌ها همچنان از اتصال فعلی تنظیم‌شده استفاده می‌کند.

### ثبت شواهد خطا

حالت پیش‌فرض دستی است. مدیر سیستم یا ناشر Jira در تب **لاگ خطا**ی پرونده، **جست‌وجو و ثبت کامنت داخلی** را می‌زند. Radpa با Request ID یا Trace ID، لاگ‌ها، traceها و metricها را از Elasticsearch می‌خواند، خلاصه و timeline را در کامنت داخلی می‌گذارد و JSON کامل شواهد را پیوست می‌کند. اگر شناسه در تیکت نباشد، سرویس، محیط و زمان رخداد برای جست‌وجوی محدود لازم است. marker داخلی Jira از ثبت کامنت تکراری جلوگیری می‌کند.

`RADPA_JIRA_LOG_AUTOMATIC=true` پس از دریافت درخواست باز Service Desk، همان بستهٔ کامل لاگ، trace و metric را یک‌بار ثبت می‌کند تا پیش از رسیدگی انسانی شواهد باقی بماند. حالت پیش‌فرض دستی است و ثبت را به فشردن دکمه موکول می‌کند. برای ثبت داخلی، `RADPA_JSM_URL` و `JIRA_EMAIL` را تنظیم کنید و مجوز خواندن درخواست، بارگذاری پیوست و ثبت کامنت داخلی را به حساب سرویس بدهید. نشانی Jira خواندنی و Service Management باید به همان سایت و مسیر نصب اشاره کنند. [راهنمای دمو](DEMO.md)

### Durable Jira event intake and automatic customer messages

`POST /webhooks/jira` accepts raw Jira webhook payloads only when `RADPA_JIRA_WEBHOOK_ENABLED=true` and a secret of at least 32 characters is configured in `RADPA_JIRA_WEBHOOK_SECRET`. Verify `X-Hub-Signature: sha256=<HMAC of raw body>` using the same secret registered in Jira. Configure issue-created/updated and comment-created/updated/deleted events. The endpoint stores only the payload digest and issue key, claims events with leases, and rereads the live issue within the configured JQL. Retried/out-of-order notifications never apply an old event snapshot. Polling remains available for recovery. See [Atlassian webhook signing](https://developer.atlassian.com/cloud/jira/platform/webhooks/).

Background writes remain OFF. To opt in on an authorized test environment, configure `RADPA_JIRA_AUTOMATION_ENABLED=true` and `RADPA_JIRA_AUTOMATION_USERNAME` as one explicit analyst whose active permissions include Jira read, ticket write and Jira publish. That analyst's independent message modes/templates are applied; a MANUAL policy is never sent by the scheduler. This explicit owner prevents conflicts between analysts with different preferences. OAuth/manual review keeps using the connected analyst. No credentials or enabled flags are shipped.

Acknowledgement is sent first; a grounded clarification follows only after its successful status transition. The wait starts at the successful clarification POST, not at analysis. A partial reply causes a new content-specific request and a new wait after its successful POST. `RADPA_JIRA_SUPPORT_STATUS` must identify the target support status before expired requests can be handed over in Jira. The durable handover outbox rechecks human ownership and target state; otherwise local handover remains visible without claiming Jira changed. `RADPA_JIRA_URGENT_PRIORITIES` configures urgency (demo default Highest).

### Analyst dashboard and notification delivery history

Submitted Jira desk filters are saved per signed-in analyst and restored on the next visit. These are display preferences; product selection does not grant or restrict Jira permissions. Application RBAC and the connected Jira account remain the access boundaries. `radpa.jira.product-field` and `radpa.jira.customers-field` can explicitly identify existing `customfield_<id>` fields when names are ambiguous.

Email settings now show the analyst's own delivery history. After checking the mail system, an analyst can mark a failed/uncertain delivery as confirmed or abandon it; neither operation resends email. The actor and reconciliation time are retained. Email templates reject unsupported placeholders, and enabled notifications require a valid email address. Existing policy is retained: only newly created tickets after the saved subscription time generate notifications; changing filters does not backfill old tickets.


### Jira improvement training and closure workflows

Open **پیشنهادها و تنظیمات ردپا** from the dashboard or Jira desk to configure improvement creation and training delivery independently. Each supports manual approval or automatic mode. A connected analyst account can be authorized there without enabling AI review. Recurrence thresholds are configurable demo defaults (3 reports / 90 days / 0.65 title similarity), scoped to product, customer and project. They are candidate detection criteria, not proof of a shared cause. Training requires a knowledge reviewer to approve a precise applicability rule backed by an exact accessible Jira quote. Internal notes are always recorded for an accepted training action; public guidance is a separate opt-in.

Open **نتیجهٔ تیکت‌های بسته‌شده** for owned and unassigned closure checklists. Owned pending forms appear automatically when no other modal is open. Drafts survive closing the form and reloading; submissions save a draft before any remote operation. Unknown causes may remain empty. Final human results become retrievable knowledge pending review, and explicit submission publishes a structured internal comment on the matching closed JSM request. This is the only closed/human-owned write exception; it does not permit automatic comments during human handling. Reviewers can version checklist items; old forms retain their original definitions. Reopening retains earlier answers and a subsequent observed closure gets a new cycle. Initially imported closed history does not generate a backlog of popups.

See [the workflow and acceptance guide](JIRA_WORKFLOWS.md) for the routes, deployment requirements and remaining environment validation. Every new automatic writer is disabled in shipped configuration. Use a separate database per Jira site; no live Jira, SMTP, AI or Elastic endpoint is required to run the automated tests.
