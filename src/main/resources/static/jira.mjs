const root = "/integrations/jira";
const refreshIntervalMs = 15000;
let configured = false;
let internalCommentsConfigured = false;
let page, issue, error, pending;
let cursors = [null];
let requestId = 0;
let nextRefreshAt = 0;
let polling = false;

export async function loadJiraStatus(api, render) {
    const id = ++requestId;
    configured = false;
    internalCommentsConfigured = false;
    page = issue = error = null;
    cursors = [null];
    pending = true;
    render();
    try {
        const status = await api("GET", root + "/status");
        if (id !== requestId) return;
        configured = status.configured;
        internalCommentsConfigured = status.internalCommentsConfigured;
        if (configured) {
            nextRefreshAt = Date.now() + refreshIntervalMs;
            const first = await api("GET", root + "/issues");
            if (id === requestId) page = first;
        }
    } catch (failure) {
        if (id === requestId) error = failure.message;
    } finally {
        if (id === requestId) {
            pending = false;
            render();
        }
    }
}


export async function refreshJiraIssues(api, render) {
    if (!configured || pending || polling || cursors.length > 1 || Date.now() < nextRefreshAt) return;
    const id = requestId;
    polling = true;
    nextRefreshAt = Date.now() + refreshIntervalMs;
    try {
        const next = await api("GET", root + "/issues");
        if (id !== requestId) return;
        const changed = error || JSON.stringify(next) !== JSON.stringify(page);
        page = next;
        error = null;
        if (changed) render();
    } catch (failure) {
        if (id === requestId && error !== failure.message) {
            error = failure.message;
            render();
        }
    } finally {
        polling = false;
    }
}

export async function runJiraAction(action, key, api, render) {
    if (pending) return;
    if (action === "refresh") return loadJiraStatus(api, render);
    const id = ++requestId;
    pending = true;
    error = null;
    issue = null;
    render();
    try {
        if (action === "read") {
            const detail = await api("GET", root + "/issues/" + encodeURIComponent(key));
            if (id === requestId) issue = detail;
        } else {
            const nextCursors = action === "next" ? [...cursors, page.nextCursor] : cursors.slice(0, -1);
            const cursor = nextCursors.at(-1);
            const next = await api("GET", root + "/issues" + (cursor ? "?cursor=" + encodeURIComponent(cursor) : ""));
            if (id === requestId) {
                cursors = nextCursors;
                page = next;
            }
        }
    } catch (failure) {
        if (id === requestId) error = failure.message;
    } finally {
        if (id === requestId) {
            pending = false;
            render();
            if (issue) document.getElementById("jira-issue-title")?.focus();
        }
    }
}

function issueLink(value, esc) {
    try {
        const url = new URL(value);
        if (["https:", "http:"].includes(url.protocol) && !url.username && !url.password) {
            return `<a class="desk-primary-link" href="${esc(url.href)}" target="_blank" rel="noopener noreferrer">مشاهده در جیرا</a>`;
        }
    } catch {}
    return "";
}

export function jiraView(esc, fa, date) {
    const disabled = pending ? " disabled" : "";
    return `
    ${jiraLogView(esc)}
    <div class="board jira-board">
    <section class="ticket-list jira-list" aria-labelledby="jira-list-title" aria-busy="${Boolean(pending)}">
      <div class="list-head">
        <h2 id="jira-list-title">فهرست تیکت‌ها</h2>
        <button type="button" class="secondary" data-jira-action="refresh"${disabled}>تازه‌سازی تیکت‌ها</button>
      </div>
      ${pending ? '<p class="notice" role="status">در حال خواندن از جیرا…</p>' : ""}
      ${error ? `<p class="notice warning" role="alert">${esc(error)}</p>` : ""}
      ${!configured && !error && !pending ? '<p class="notice">اتصال جیرا را در تنظیمات سرور ردپا وارد کنید.</p>' : ""}
      ${page?.issues.map(row => `
        <button type="button" class="ticket-row${issue?.summary.key === row.key ? " selected" : ""}"
            data-jira-action="read" data-key="${esc(row.key)}" aria-pressed="${issue?.summary.key === row.key}"${disabled}>
          <span class="row-meta"><bdi class="ticket-key">${esc(row.key)}</bdi><span class="badge">${esc(row.status)}</span></span>
          <span class="row-title">${esc(row.title)}</span>
        </button>`).join("") ?? ""}
      ${page?.issues.length === 0 ? '<p class="empty">تیکتی در این صفحه پیدا نشد.</p>' : ""}
      ${cursors.length > 1 || page?.nextCursor ? `<div class="actions jira-pagination">
        <button type="button" class="secondary" data-jira-action="previous"${pending || cursors.length < 2 ? " disabled" : ""}>صفحهٔ قبل</button>
        <button type="button" class="secondary" data-jira-action="next"${pending || !page?.nextCursor ? " disabled" : ""}>صفحهٔ بعد</button>
      </div>` : ""}
    </section>
    ${issue ? `<section class="detail jira-detail" aria-labelledby="jira-issue-title">
      <div class="detail-top">
        <div class="detail-meta"><bdi class="ticket-key">${esc(issue.summary.key)}</bdi><span class="badge">${esc(issue.summary.status)}</span></div>
        <h2 id="jira-issue-title" tabindex="-1">${esc(issue.summary.title)}</h2>
        ${issueLink(issue.browseUrl, esc)}
      </div>
      <div class="detail-main">
        <h3 class="section-title">شرح تیکت</h3>
        <p class="description">${esc(issue.description) || "شرحی برای این تیکت ثبت نشده است."}</p>
        <h3 class="section-title">کامنت‌ها</h3>
        ${issue.totalComments > issue.comments.length ? `<p class="small">${fa(issue.comments.length)} کامنت از ${fa(issue.totalComments)} کامنت نمایش داده شده است.</p>` : ""}
        ${!issue.commentsAvailable ? '<p class="notice warning" role="status">کامنت‌ها در دسترس نیستند. می‌توانید تیکت را در جیرا باز کنید.</p>' : issue.comments.map(comment => `<article class="comment">
          <div class="row-meta"><bdi>${esc(comment.author)}</bdi>${comment.created && Number.isFinite(Date.parse(comment.created))
              ? `<time datetime="${esc(comment.created)}">${esc(date(comment.created))}</time>` : ""}</div>
          <p class="description">${esc(comment.body)}</p>
        </article>`).join("") || '<p class="empty">کامنتی برای نمایش وجود ندارد.</p>'}
      </div>
    </section>` : ""}
    </div>`;
}

let logRun = {issueKey: "", pending: false};

export async function publishJiraLog(issueKey, api, render) {
    if (!internalCommentsConfigured || logRun.pending) return;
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
    const disabled = !internalCommentsConfigured || logRun.pending;
    return `
    <section class="panel" aria-labelledby="jira-log-title">
      <h2 id="jira-log-title">بررسی لاگ تیکت</h2>
      <p>با درخواست دستی، ردپا لاگ‌ها، traceها و متریک‌های مرتبط را از Elasticsearch می‌خواند و در کامنت داخلی Jira همراه پیوست کامل شواهد ثبت می‌کند. در شرح تیکت Request ID یا Trace ID بگذارید؛ بدون شناسه، Service، Environment و زمان رخداد لازم است.</p>
      ${!internalCommentsConfigured ? '<p class="notice">برای ثبت کامنت داخلی، اتصال Jira Service Management و Elasticsearch را تنظیم کنید.</p>' : ""}
      <form id="jira-log-form" class="settings-line">
        <div class="field">
          <label for="jira-log-key">کلید تیکت جیرا</label>
          <input id="jira-log-key" name="issueKey" dir="ltr" placeholder="RADPA-123"
            maxlength="37" value="${esc(logRun.issueKey)}" required ${disabled ? "disabled" : ""}>
        </div>
        <button class="primary" type="submit" ${disabled ? "disabled" : ""}>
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
