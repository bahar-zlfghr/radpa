import { fieldLabels, phases } from "./labels.mjs";
import { jiraIssueHref, jiraTicketLink } from "./jira.mjs";

const supportPhases = ["support", "ready", "handling"];
const filters = [
  ["all", "همه"],
  ["attention", "نیازمند اقدام"],
  ["new", "بررسی اولیه"],
  ["waiting", "منتظر پاسخ"],
  ["support", "پشتیبانی"],
  ["handling", "در حال رسیدگی"],
  ["resolved", "بسته‌شده"],
];
const tabs = [
  ["overview", "خلاصه"],
  ["comments", "مکاتبات"],
  ["evidence", "شواهد"],
  ["suggestions", "پیشنهاد ردپا"],
  ["history", "رویدادها"],
];

function searchText(value) {
  return String(value || "").toLowerCase().replace(/[يى]/g, "ی").replace(/ك/g, "ک")
    .replace(/[\u200c\u200d]/g, " ").replace(/[۰-۹]/g, digit => String("۰۱۲۳۴۵۶۷۸۹".indexOf(digit)))
    .replace(/[٠-٩]/g, digit => String("٠١٢٣٤٥٦٧٨٩".indexOf(digit)))
    .replace(/\s+/g, " ").trim();
}

export function dashboardQueue(ticket) {
  if (ticket.phase === "resolved") return "resolved";
  if (ticket.humanStarted || ticket.phase === "handling") return "handling";
  if (ticket.phase === "waiting") return "waiting";
  return "attention";
}

export function filterTickets(tickets, { filter, source, query }) {
  const terms = searchText(query).split(" ").filter(Boolean);
  return tickets.filter(ticket => {
    if (source !== "all" && (source === "jira") !== Boolean(ticket.jiraIssueId)) return false;
    if (["attention", "waiting", "handling", "resolved"].includes(filter)) {
      if (dashboardQueue(ticket) !== filter) return false;
    } else if (filter === "support" ? !supportPhases.includes(ticket.phase)
        : filter !== "all" && filter !== ticket.phase) return false;
    const text = searchText([ticket.key, ticket.title, ticket.description, ticket.module].join(" "));
    return terms.every(term => text.includes(term));
  });
}

export function renderDesk(tickets, desk, helpers) {
  const { esc, fa } = helpers;
  const visible = filterTickets(tickets, desk);
  return `
    <div class="board desk-board${desk.mobileDetail ? " desk-show-detail" : ""}">
      <section class="ticket-list desk-queue" aria-labelledby="queue-title">
        <div class="list-head">
          <div class="queue-heading"><h2 id="queue-title" tabindex="-1">صف تیکت‌ها</h2><span id="visible-count" aria-live="polite">${fa(visible.length)} تیکت</span></div>
          <label class="sr-only" for="search">جست‌وجوی عنوان یا کلید تیکت</label>
          <div class="desk-search">
            <input id="search" class="search" type="search" placeholder="جست‌وجوی عنوان یا شمارهٔ تیکت" value="${esc(desk.query)}">
          </div>
          <div class="queue-filters">
            <div class="filters" aria-label="فیلتر وضعیت">
              ${filters.map(([id, name]) => `<button type="button" data-filter="${id}" class="${desk.filter === id ? "active" : ""}" aria-pressed="${desk.filter === id}">${name}</button>`).join("")}
            </div>
            <label class="source-filter">منبع
              <select id="ticket-source">
                ${[["all", "همه"], ["jira", "جیرا"], ["local", "محلی"]].map(([id, name]) =>
                  `<option value="${id}"${desk.source === id ? " selected" : ""}>${name}</option>`).join("")}
              </select>
            </label>
          </div>
        </div>
        <div id="rows">${renderRows(visible, desk, helpers)}</div>
      </section>
      <section class="detail desk-detail" id="detail" aria-label="پروندهٔ تیکت">
        ${renderTicket(visible.find(t => t.id === desk.selected), desk.detailTab, helpers)}
      </section>
    </div>`;
}

export function renderRows(tickets, desk, { esc, badge, date }) {
  if (!tickets.length) {
    const filtered = desk.query || desk.filter !== "all" || desk.source !== "all";
    return `<div class="empty desk-empty">${filtered ? "تیکتی با این مشخصات پیدا نشد." : "هنوز تیکتی در صف نیست."}
      ${filtered ? '<button type="button" class="secondary" data-desk-reset>پاک کردن فیلترها</button>' : ""}</div>`;
  }
  return tickets.map(ticket => {
    const active = desk.selected === ticket.id;
    const origin = ticket.jiraIssueId ? "جیرا" : ticket.module === "نامشخص" ? "محلی" : ticket.module;
    return `
      <button type="button" class="ticket-row${active ? " selected" : ""}" data-ticket="${esc(ticket.id)}" aria-pressed="${active}">
        <span class="row-meta"><span class="ticket-key">${esc(ticket.key)}</span><span class="row-source">${esc(origin)}</span></span>
        <span class="row-title">${esc(ticket.title)}</span>
        <span class="row-meta">${badge(ticket)}${ticket.urgent ? '<span class="urgent">فوری</span>' : `<time>${date(ticket.createdAt)}</time>`}</span>
        <span class="row-next">${esc(nextAction(ticket)[0])}</span>
      </button>`;
  }).join("");
}

export function nextAction(ticket) {
  if (ticket.jiraUnavailable) return ["دیگر در جیرا در دسترس نیست", "ارسال خودکار کامنت متوقف است. مکاتبات و رویدادهای این پرونده در ردپا در دسترس‌اند."];
  if (ticket.phase === "resolved") return ["پرونده بسته است", "جزئیات و رویدادهای این تیکت برای مرور در دسترس‌اند."];
  if (ticket.humanStarted || ticket.phase === "handling") return ["رسیدگی با پشتیبان است", "پس از بررسی، نتیجهٔ رسیدگی را ثبت کنید.", "resolve", "ثبت نتیجه"];
  if (ticket.urgent) return ["این تیکت فوری است", "رسیدگی را بدون انتظار برای تکمیل اطلاعات شروع کنید.", "start", "شروع رسیدگی"];
  if (jiraIssueHref(ticket)) {
    if (ticket.jiraCommentId) return ["کامنت در جیرا ثبت شد", "متن ارسال‌شده را در همان تیکت بررسی کنید.", "jira-link", "مشاهدهٔ کامنت"];
    if (ticket.jiraCommentAttempted) return ["نتیجهٔ ثبت کامنت نامشخص است", "قبل از اقدام بعدی، مکاتبات تیکت را در جیرا بررسی کنید.", "jira-link", "مشاهدهٔ تیکت در جیرا"];
    if (jiraDraft(ticket)) return ["پیش‌نویس کامنت آماده است", "سؤال پیشنهادی ردپا برای این تیکت را بررسی کنید.", "jira-draft", "دیدن پیش‌نویس"];
    if (ticket.key === "RADPA-1") return ["کامنت نیاز به بازبینی دارد", "شاهد و متن پیشنهادی را پیش از ثبت در جیرا بررسی کنید.", "jira-review", "بازبینی در جیرا"];
  }
  if (ticket.phase === "waiting") return ["منتظر پاسخ درخواست‌کننده", "وقتی پاسخ رسید، آن را در پرونده ثبت کنید.", "reply", "ثبت پاسخ تکمیلی"];
  if (ticket.phase === "ready") return ["پرونده برای تحویل آماده است", "اطلاعات لازم جمع شده و پرونده آمادهٔ بررسی پشتیبان است.", "handover", "تحویل به پشتیبان"];
  if (ticket.phase === "support") return ["تیکت در صف پشتیبان است", "پرونده را مرور کنید و رسیدگی را به عهده بگیرید.", "start", "شروع رسیدگی"];
  return ["بررسی اولیه لازم است", "ردپا شرح تیکت را برای یافتن سابقهٔ مرتبط بررسی می‌کند.", "analyze", "بررسی با ردپا"];
}

function actionButton(action, label, style = "secondary") {
  return action ? `<button type="button" class="${style}" data-action="${action}">${label}</button>` : "";
}

function primaryAction(ticket, action, label) {
  if (action === "jira-draft") return `<button type="button" class="primary" data-tab="suggestions">${label}</button>`;
  if (action === "jira-review") return `<button type="button" class="primary" data-nav="jira">${label}</button>`;
  if (action === "jira-link") {
    return `<a class="desk-primary-link" href="${jiraIssueHref(ticket, true)}" target="_blank" rel="noopener">${label}</a>`;
  }
  return actionButton(action, label, "primary");
}

function secondaryActions(ticket, primary) {
  if (ticket.phase === "resolved") return "";
  if (ticket.humanStarted || ticket.phase === "handling") {
    return actionButton("analyze", "به‌روزرسانی پیشنهادها");
  }
  const review = primary !== "analyze" ? actionButton("analyze", "بررسی دوباره") : "";
  const start = primary !== "start" ? actionButton("start", "شروع رسیدگی انسانی") : "";
  return review + start;
}

function jiraStatus(ticket) {
  if (!ticket.jiraIssueId) return "";
  if (ticket.jiraUnavailable) return '<span class="badge waiting">جیرا در دسترس نیست</span>';
  if (ticket.jiraCommentId) return '<span class="badge resolved">کامنت در جیرا ثبت شد</span>';
  if (ticket.jiraCommentAttempted) return '<span class="badge waiting">نتیجهٔ ثبت نامشخص</span>';
  if (jiraDraft(ticket)) return '<span class="badge waiting">پیش‌نویس جیرا</span>';
  return "";
}

function jiraDraft(ticket) {
  return ticket.suggestions.some(s => s.text.startsWith("پیگیری آزمایشی ردپا"));
}

export function renderTicket(ticket, detailTab, helpers) {
  if (!ticket) return '<div class="empty">برای دیدن جزئیات، یک تیکت از صف انتخاب کنید.</div>';
  const { esc, badge, now, fa } = helpers;
  const [title, description, action, label] = nextAction(ticket);
  const remaining = ticket.phase === "waiting" && ticket.deadline
    ? `<small class="deadline">${fa(Math.max(0, Math.ceil((ticket.deadline - now()) / 60000)))} دقیقه تا تحویل به پشتیبان</small>`
    : "";
  return `
    <div class="detail-top desk-ticket-header">
      <button class="desk-back" type="button" data-back-to-queue>بازگشت به صف تیکت‌ها</button>
      <div class="detail-meta">${jiraTicketLink(ticket, esc)}${badge(ticket)}
        ${ticket.jiraStatusName && !ticket.jiraUnavailable ? `<span class="badge">وضعیت جیرا · <bdi>${esc(ticket.jiraStatusName)}</bdi></span>` : ""}
        ${ticket.urgent ? '<span class="urgent">فوری</span>' : ""}${jiraStatus(ticket)}</div>
      <h2 tabindex="-1" id="active-ticket-title">${esc(ticket.title)}</h2>
    </div>
    <div class="detail-main desk-ticket-body">
      <section class="desk-next${ticket.urgent || ticket.jiraUnavailable ? " desk-next-urgent" : ""}" aria-labelledby="next-step-title">
        <div><small class="next-kicker">قدم بعدی</small><h3 id="next-step-title">${title}</h3><p>${description}</p>${remaining}</div>
        ${primaryAction(ticket, action, label)}
      </section>
      <div class="actions desk-secondary-actions">
        ${secondaryActions(ticket, action)}
      </div>
      <div class="tabs desk-tabs" role="group" aria-label="بخش‌های پرونده">
        ${tabs.map(([id, name]) => `<button type="button" data-tab="${id}" class="${detailTab === id ? "active" : ""}" aria-pressed="${detailTab === id}">${name}</button>`).join("")}
      </div>
      <div id="desk-tab-content">${tabContent(ticket, detailTab, helpers)}</div>
    </div>`;
}

function tabContent(ticket, tab, { esc, fa, date, evidenceCards }) {
  if (tab === "overview") {
    const fields = Object.entries(ticket.fields);
    return `<h3 class="section-title">شرح درخواست</h3>
      <p class="description">${esc(ticket.description) || "برای این تیکت شرحی ثبت نشده است."}</p>
      ${fields.length ? `<div class="missing">${fields.map(([id, value]) => `<span>${esc(fieldLabels[id])}: ${esc(value)}</span>`).join("")}</div>` : ""}
      ${!ticket.humanStarted && ticket.missing.length ? `<h3 class="section-title">اطلاعات لازم برای بررسی</h3>
        <div class="missing">${ticket.missing.map(id => `<span>${esc(fieldLabels[id])}</span>`).join("")}</div>` : ""}
      ${!ticket.humanStarted && ticket.routeSuggestion ? `<p class="notice">${esc(ticket.routeSuggestion)}</p>` : ""}`;
  }
  if (tab === "evidence") return ticket.evidence.length ? evidenceCards(ticket.evidence)
    : '<div class="empty">هنوز شاهدی برای نمایش وجود ندارد.</div>';
  if (tab === "suggestions") return ticket.suggestions.length
    ? ticket.suggestions.map(s => `<div class="notice">${esc(s.text)}</div>${evidenceCards(s.evidence)}`).join("")
    : '<div class="empty">هنوز پیشنهادی برای این تیکت ثبت نشده است.</div>';
  if (tab === "history") return `<div class="timeline">${[...ticket.events].reverse().map(e =>
    `<div class="event">${esc(e.text)}<time>${date(e.at)}${e.kind === "human" ? " · اقدام انسانی" : ""}</time></div>`).join("")}</div>`;
  const messages = ticket.comments.length ? ticket.comments.map(c => `
    <article class="comment ${esc(c.kind)}">
      <div class="comment-head"><strong>${esc(c.author)}</strong><time>${date(c.at)}</time></div>
      <p>${esc(c.text)}</p>
      ${c.kind === "bot" ? `<small>${fa(c.evidenceIds.length)} شاهد</small>` : ""}
    </article>`).join("") : '<div class="empty">هنوز مکاتبه‌ای در ردپا ثبت نشده است.</div>';
  return messages + (ticket.phase === "resolved" ? ""
    : '<div class="comment-actions">' + actionButton("reply", "ثبت پاسخ درخواست‌کننده") + '</div>');
}
