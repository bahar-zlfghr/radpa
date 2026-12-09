let connection = null;
let preview = null;
let publication = null;
let pending = false;
let error = "";
let demo = null;
let demoPending = false;
let logRun = {issueKey: "", pending: false};

export async function publishJiraLog(issueKey, api, render) {
    if (logRun.pending) return;
    logRun = {issueKey, pending: true};
    render();
    try {
        logRun.result = await api("POST", "/integrations/jira/log-comment", {issueKey});
    } catch (failure) {
        logRun.error = failure.message;
    } finally {
        logRun.pending = false;
        render();
    }
}

function jiraLogView(esc) {
    const result = logRun.result;
    return `
    <section class="panel" aria-labelledby="jira-log-title">
      <h2 id="jira-log-title">بررسی لاگ تیکت</h2>
      <p>ردپا Request ID را از خط جداگانهٔ شرح تیکت می‌خواند و خلاصهٔ خطا را در کامنت داخلی همان تیکت ثبت می‌کند.</p>
      <form id="jira-log-form" class="settings-line">
        <div class="field">
          <label for="jira-log-key">کلید تیکت جیرا</label>
          <input id="jira-log-key" name="issueKey" dir="ltr" placeholder="RADPA-123"
            maxlength="37" value="${esc(logRun.issueKey)}" required ${logRun.pending ? "disabled" : ""}>
        </div>
        <button class="primary" type="submit" ${logRun.pending ? "disabled" : ""}>
          ${logRun.pending ? "در حال بررسی…" : "جست‌وجو و ثبت کامنت داخلی"}
        </button>
      </form>
      ${logRun.error ? `<p class="notice warning" role="alert">${esc(logRun.error)}</p>` : ""}
      ${result ? `
        <p class="notice green" role="status">${result.alreadyPosted ? "کامنت داخلی از قبل موجود است." : "کامنت داخلی ثبت شد."}
          <bdi>${esc(result.issueKey)}</bdi> · ${esc(result.commentId)}</p>
        <pre class="jira-log-summary" dir="auto">${esc(result.comment)}</pre>
      ` : ""}
    </section>`;
}

export function jiraIssueHref(ticket, preferComment = false) {
    if (ticket.jiraUnavailable || !ticket.jiraIssueId || !/^RADPA-[1-9][0-9]{0,20}$/.test(ticket.key)) {
        return "";
    }
    const url = "https://radpa-echo.atlassian.net/browse/" + ticket.key;
    return preferComment && /^[0-9]{1,32}$/.test(ticket.jiraCommentId || "")
        ? url + "?focusedCommentId=" + ticket.jiraCommentId : url;
}

export function jiraTicketLink(ticket, esc) {
    const key = esc(ticket.key);
    const issueUrl = jiraIssueHref(ticket);
    if (!issueUrl) return '<span class="ticket-key">' + key + '</span>';
    const comment = /^[0-9]{1,32}$/.test(ticket.jiraCommentId || "")
        ? ' · <a href="' + jiraIssueHref(ticket, true)
        + '" target="_blank" rel="noopener">کامنت ردپا در جیرا</a>'
        : "";
    return '<a class="ticket-key" href="' + issueUrl + '" target="_blank" rel="noopener">'
        + key + '</a>' + comment;
}

export async function loadJiraStatus(api) {
    try {
        connection = await api("GET", "/integrations/jira/status");
        error = "";
    } catch (failure) {
        error = failure.message;
    }
}

export function jiraView(esc) {
    const refresh = connection?.configured
        ? '<button class="primary" data-jira-action="preview"' + (pending ? " disabled" : "") + '>خواندن RADPA-1</button>'
        : '<p class="notice">ایمیل و توکن حساب جیرا را در محیط اجرای ردپا تنظیم کنید.</p>';
    const ticket = preview ? `
    <section class="detail" aria-labelledby="jira-ticket-title">
      <div class="detail-top">
        <div class="detail-meta">
          <a class="ticket-key" href="${esc(preview.issueUrl)}" target="_blank" rel="noopener">${esc(preview.issueKey)}</a>
          <span class="badge">${esc(preview.status)}</span>
        </div>
        <h2 id="jira-ticket-title">${esc(preview.title)}</h2>
      </div>
      <div class="detail-main">
        ${preview.comment && preview.evidence ? `
          <section class="evidence-box" aria-labelledby="jira-evidence-title">
            <div class="row-meta">
              <h3 id="jira-evidence-title">شاهد سؤال</h3>
              <a class="ticket-key" href="${esc(preview.evidence.issueUrl)}" target="_blank" rel="noopener">${esc(preview.evidence.issueKey)}</a>
            </div>
            <h4>${esc(preview.evidence.title)}</h4>
            <p>${esc(preview.evidence.reason)}</p>
          </section>
          <h3 class="section-title">پیش‌نمایش کامنت</h3>
          <div class="comment bot"><p>${esc(preview.comment)}</p></div>
          ${publication ? `<p class="notice green" role="status">
            ${publication.alreadyPosted ? "این کامنت قبلاً ثبت شده است." : "کامنت در جیرا ثبت شد."}
            <a href="${esc(publication.commentUrl)}" target="_blank" rel="noopener">مشاهدهٔ کامنت</a>
          </p>` : `<div class="comment-actions">
            <button class="primary" data-jira-action="publish"${pending ? " disabled" : ""}>تأیید و ثبت کامنت در جیرا</button>
          </div>`}
        ` : `<p class="notice warning" role="status">${esc(preview.blockedReason || "برای دریافت شاهد، ردپا را دوباره اجرا کنید.")}</p>`}
      </div>
    </section>` : "";
    return `
    ${jiraLogView(esc)}
    <section class="panel" aria-labelledby="jira-demo-title">
      <h2 id="jira-demo-title">آزمون پاسخ OpenAI</h2>
      <p>سناریوی ساختگی «خطا هنگام ذخیرهٔ فاکتور فروش»، با شرح «خطا رخ می‌دهد.»</p>
      <button class="primary" data-jira-action="demo"${demoPending ? " disabled" : ""}>${demoPending ? "در حال تحلیل…" : "تولید پیش‌نویس از سوابق"}</button>
      ${demo ? `<div class="notice" role="status">سوابق خوانده‌شده: ${esc(demo.indexedTickets)} · سوابق مشابه: ${esc(demo.relatedCases)}</div>
        <p>${esc(demo.draft || demo.message)}</p>` : ""}
    </section>
    <section class="panel" aria-labelledby="jira-connection-title">
      <h2 id="jira-connection-title">بازبینی کامنت RADPA-1</h2>
      <p>برای تیکت‌های دریافت‌شده از جیرا، در میز کار منبع «جیرا» را انتخاب کنید.</p>
      <div class="actions">${refresh}</div>
      ${pending ? '<p class="small" role="status">در حال ارتباط با جیرا…</p>' : ""}
      ${error ? `<p class="notice warning" role="alert">${esc(error)}</p>` : ""}
    </section>
    ${ticket}`;
}

export async function runJiraAction(action, api, render) {
    if (action === "demo") {
        if (demoPending) return;
        demoPending = true;
        demo = null;
        render();
        try {
            demo = await api("POST", "/ai/demo");
        } catch (failure) {
            demo = {indexedTickets: "—", relatedCases: "—", message: failure.message};
        } finally {
            demoPending = false;
            render();
        }
        return;
    }
    if (pending) return;
    pending = true;
    error = "";
    if (action === "preview") {
        preview = null;
        publication = null;
    }
    render();
    try {
        if (action === "preview") {
            preview = await api("POST", "/integrations/jira/preview");
        } else if (action === "publish" && preview?.evidence && preview.previewId && !publication) {
            publication = await api("POST", "/integrations/jira/publish", {previewId: preview.previewId});
        }
    } catch (failure) {
        error = failure.message;
        if (failure.status === 409) preview = null;
    } finally {
        pending = false;
        render();
    }
}
