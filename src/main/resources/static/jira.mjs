export function loadJiraStatus(api, verify = false) {
    return api("GET", "/integrations/jira/status" + (verify ? "?verify=true" : ""));
}

export function jiraSettingsView({data, error, pending}, intakeEnabled, esc) {
    return `
      <section class="panel" aria-labelledby="jira-settings-title">
        <div class="row-meta">
          <h2 id="jira-settings-title">اتصال جیرا</h2>
          <button type="button" class="secondary" data-action="jira-status-check" ${pending ? "disabled" : ""}>
            ${pending ? "در حال بررسی…" : "بررسی اتصال"}
          </button>
        </div>
        ${data ? `<ul>
          <li>اتصال خواندنی: ${data.configured ? "تنظیم شده" : "تنظیم نشده"}</li>
          <li>دریافت خودکار در میز: ${intakeEnabled ? "فعال" : "غیرفعال"}</li>
          <li>پیکربندی ثبت شواهد: ${data.internalCommentsConfigured ? "تکمیل شده" : "تکمیل نشده"}</li>
          <li>شیوهٔ ثبت خلاصهٔ لاگ: ${data.logAutomatic ? "خودکار" : "دستی"}</li>
        </ul>` : ""}
        ${data?.reachable && !error ? '<p class="notice green" role="status">خواندن از جیرا موفق بود.</p>' : ""}
        ${error ? `<p class="notice warning" role="alert">${esc(error)}</p>` : ""}
      </section>`;
}

export function publishJiraLog(ticketId, api) {
    return api("POST", "/tickets/" + encodeURIComponent(ticketId) + "/jira-log");
}

export function jiraLogView({pending, error, result}, status, projectType, esc) {
    const configured = status?.internalCommentsConfigured;
    const available = projectType === "service_desk";
    return `
      <h3 class="section-title">خلاصهٔ لاگ خطا</h3>
      <p>با فشردن دکمه، ردپا لاگ‌ها، traceها و متریک‌های مرتبط با Request ID یا Trace ID پرونده را جست‌وجو می‌کند؛ خلاصه را در کامنت داخلی می‌گذارد و JSON کامل شواهد را پیوست می‌کند.</p>
      ${projectType && !available ? '<p class="notice">ثبت کامنت داخلی برای درخواست‌های Jira Service Management در دسترس است.</p>' : ""}
      ${configured === false ? '<p class="notice">برای این کار اتصال Jira Service Management و Elasticsearch را تنظیم کنید.</p>' : ""}
      ${configured === undefined ? '<p class="notice">وضعیت اتصال ثبت لاگ هنوز تأیید نشده است.</p>' : ""}
      ${status?.logAutomatic ? '<p class="notice">شیوهٔ ثبت خلاصهٔ لاگ خودکار است.</p>' : `
      <button type="button" class="primary" data-action="jira-log-publish" ${!configured || !available || pending ? "disabled" : ""}>
        ${pending ? "در حال جست‌وجو و ثبت…" : "جست‌وجو و ثبت کامنت داخلی"}
      </button>`}
      ${error ? `<p class="notice warning" role="alert">${esc(error)}</p>` : ""}
      ${result ? `
        <p class="notice green" role="status">${result.alreadyPosted ? "کامنت داخلی از قبل موجود است." : "کامنت داخلی ثبت شد."}
          <bdi>${esc(result.issueKey)}</bdi> · ${esc(result.commentId)}</p>
        <pre class="jira-log-summary" dir="auto">${esc(result.comment)}</pre>` : ""}`;
}
