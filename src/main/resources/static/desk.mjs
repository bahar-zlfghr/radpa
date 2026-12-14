import { fieldLabels, phases } from "./labels.mjs";
import {jiraOpenLink, ticketIcon} from "./ticket-icons.mjs";

const supportPhases = ["support", "ready", "handling"];
export const filters = [
  ["all", "همه"],
  ["attention", "نیازمند اقدام"],
  ["waiting", "منتظر اطلاعات"],
  ["handling", "در حال رسیدگی"],
  ["resolved", "پایان‌یافته"],
];
export function queueTitle(filter) {
  if (filter === "all") return "همهٔ درخواست‌ها";
  if (filter === "attention") return "درخواست‌های نیازمند اقدام";
  return filters.find(([id]) => id === filter)?.[1] ?? "درخواست‌ها";
}
const tabs = [
  ["overview", "شرح تیکت"],
  ["comments", "پاسخ‌ها"],
  ["analysis", "بررسی ردپا"],
  ["history", "رویدادها"],
];

export function searchText(value) {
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

export function ticketTitle(ticket) {
  return ticket.jiraTitle ?? ticket.title;
}

export function filterTickets(tickets, { filter, query }) {
  const terms = searchText(query).split(" ").filter(Boolean);
  return tickets.filter(ticket => {
    if (["attention", "waiting", "handling", "resolved"].includes(filter)) {
      if (dashboardQueue(ticket) !== filter) return false;
    } else if (filter === "support" ? !supportPhases.includes(ticket.phase)
        : filter !== "all" && filter !== ticket.phase) return false;
    const text = searchText([ticket.key, ticketTitle(ticket), ticket.description, ticket.module].join(" "));
    return terms.every(term => text.includes(term));
  });
}

export function deskSelection(tickets, desk, preserve = true) {
  const visible = filterTickets(tickets, desk);
  const selected = (preserve ? tickets : visible).find(ticket => ticket.id === desk.selected);
  return {visible, ticket: selected ?? visible[0]};
}

export function renderDeskFilters(tickets, active, fa) {
  const counts = {all: tickets.length, attention: 0, waiting: 0, handling: 0, resolved: 0};
  for (const ticket of tickets) counts[dashboardQueue(ticket)]++;
  return filters.map(([id, name]) => `<button type="button" data-filter="${id}" class="${active === id ? "active" : ""}"
    aria-pressed="${active === id}">${name}<span class="queue-count">${fa(counts[id])}</span></button>`).join("");
}

export function renderDesk(tickets, desk, helpers) {
  const { esc, fa } = helpers;
  const {visible, ticket} = deskSelection(tickets, desk);
  return `
    <div class="board desk-board${desk.mobileDetail ? " desk-show-detail" : ""}">
      <section class="ticket-list desk-queue" aria-labelledby="queue-title">
        <div class="list-head">
          <div class="queue-heading"><h2 id="queue-title" tabindex="-1">${queueTitle(desk.filter)}</h2><span id="visible-count" aria-live="polite">${fa(visible.length)} تیکت</span></div>
          <label class="sr-only" for="search">جست‌وجوی عنوان یا کلید تیکت</label>
          <div class="desk-search">
            <input id="search" class="search" type="search" placeholder="جست‌وجوی عنوان یا شمارهٔ تیکت" value="${esc(desk.query)}">
          </div>
          <details class="queue-filters queue-options">
            <summary>فیلتر وضعیت</summary>
            <div class="filters" id="desk-filters" aria-label="فیلتر وضعیت">
              ${renderDeskFilters(tickets, desk.filter, fa)}
            </div>
          </details>
          ${helpers.canWriteTicket ? '<button type="button" class="secondary queue-create" data-action="new">' + helpers.icon("plus") + 'ثبت درخواست نمونه</button>' : ""}
        </div>
        <div id="rows">${renderRows(visible, desk, helpers)}</div>
      </section>
      <section class="detail desk-detail" id="detail" aria-label="پروندهٔ تیکت">
        ${renderTicket(desk.selected ? ticket : null, desk.detailTab, {...helpers, outsideFilter: ticket && !visible.includes(ticket)})}
      </section>
    </div>`;
}

export function renderRows(tickets, desk, { esc, badge, date }) {
  if (!tickets.length) {
    const filtered = desk.query || desk.filter !== "all";
    return `<div class="empty desk-empty">${filtered ? "تیکتی با این مشخصات پیدا نشد." : "هنوز تیکتی در صف نیست."}
      ${filtered ? '<button type="button" class="secondary" data-desk-reset>پاک کردن فیلترها</button>' : ""}</div>`;
  }
  return tickets.map(ticket => {
    const active = desk.selected === ticket.id;
    const origin = ticket.jira ? "Jira" : ticket.module === "نامشخص" ? "محلی" : ticket.module;
    const phase = ticket.urgent ? "urgent" : dashboardQueue(ticket);
    return `
      <button type="button" class="ticket-row${active ? " selected" : ""}" data-ticket="${esc(ticket.id)}" aria-pressed="${active}">
        <span class="queue-dot" data-tone="${phase}" aria-hidden="true"></span>
        <span class="queue-row-body"><span class="row-title">${esc(ticketTitle(ticket))}</span>
          <span class="row-meta"><bdi class="ticket-key">${esc(ticket.key)}</bdi><span class="row-source">${esc(origin)}</span>${badge(ticket)}</span>
        </span>
        <time>${date(ticket.createdAt)}</time>
      </button>`;
  }).join("");
}

export function nextAction(ticket) {
  const startLabel = "شروع رسیدگی کارشناس";
  if (ticket.phase === "resolved") return ["نتیجهٔ رسیدگی ثبت شد", "علت و اقدام ثبت‌شده در بخش نتیجه در دسترس‌اند."];
  if (ticket.humanStarted || ticket.phase === "handling") return ["در حال رسیدگی", "پیشنهاد ردپا را مرور کنید و پس از رسیدگی، علت و اقدام انجام‌شده را ثبت کنید.", "resolve", "ثبت نتیجه"];
  if (ticket.urgent) return ["این تیکت فوری است", "رسیدگی را بدون انتظار برای تکمیل اطلاعات شروع کنید.", "start", startLabel];
  if (ticket.phase === "waiting" && ticket.jira) return ["پیگیری اطلاعات تکمیلی", "سؤال پیشنهادی را در «پاسخ‌ها» ببینید و اگر هنوز ارسال نشده، آن را در جیرا ثبت کنید."];
  if (ticket.phase === "waiting") return ["منتظر پاسخ درخواست‌کننده", "وقتی پاسخ رسید، آن را در پرونده ثبت کنید.", "reply", "ثبت پاسخ تکمیلی"];
  if (ticket.phase === "ready") return ["آمادهٔ رسیدگی", "اطلاعات لازم تکمیل شده است. می‌توانید رسیدگی را شروع کنید یا پرونده را به صف پشتیبان بسپارید.", "start", startLabel];
  if (ticket.phase === "support") return ["در صف پشتیبان", "شرح و بررسی ردپا را مرور کنید و رسیدگی را به عهده بگیرید.", "start", startLabel];
  return ["بررسی اولیه لازم است", "ردپا شرح تیکت را برای یافتن سابقهٔ مرتبط بررسی می‌کند.", "analyze", "تحلیل با ردپا"];
}

function actionButton(action, label, style = "secondary", disabled = false) {
  if (action === "analyze") return `<button type="button" class="${style} ticket-analyze case-action-label"
    data-action="analyze" title="یافتن سوابق مشابه و پیشنهاد اقدام بعدی"${disabled ? " disabled" : ""}>${ticketIcon("analyze")}<span>${label}</span></button>`;
  if (action === "start") return `<button type="button" class="${style} case-action-label" data-action="start"
    title="ثبت شروع رسیدگی توسط شما"${disabled ? " disabled" : ""}>${ticketIcon("start")}<span>${label}</span></button>`;
  return action ? `<button type="button" class="${style}" data-action="${action}"${disabled ? " disabled" : ""}>${label}</button>` : "";
}

function jiraRefreshButton() {
  const label = "به‌روزرسانی از جیرا";
  return `<button type="button" class="secondary ticket-icon" data-jira-desk-retry
    aria-label="${label}" title="${label}">${ticketIcon("refresh")}</button>`;
}

function secondaryActions(ticket, primary, busy) {
  if (ticket.phase === "resolved" || ticket.humanStarted || ticket.phase === "handling") return "";
  const handover = ticket.phase === "ready" ? actionButton("handover", "تحویل به صف پشتیبان", "secondary", busy) : "";
  const start = primary !== "start" ? actionButton("start", "شروع رسیدگی کارشناس", "secondary", busy) : "";
  return handover || start;
}

export function deskWorkflow(ticket) {
  const completed = ticket.phase === "resolved";
  const handling = ticket.humanStarted || ticket.phase === "handling";
  const waiting = ticket.phase === "waiting" && !handling;
  const steps = [{id: "review", label: "دریافت و بررسی"}];
  if (waiting || ticket.waitingSince != null || ticket.requested?.length)
    steps.push({id: "waiting", label: ticket.followupClosed && ticket.missing?.length ? "تکمیل نشده" : "پیگیری اطلاعات"});
  steps.push({id: "handling", label: "رسیدگی کارشناس"}, {id: "result", label: "ثبت نتیجه"});
  const current = completed ? "result" : waiting ? "waiting" : handling || ticket.phase !== "new" ? "handling" : "review";
  const index = steps.findIndex(step => step.id === current);
  return steps.map((step, position) => ({...step,
    state: position === index ? "current" : position < index ? "passed" : "upcoming"}));
}

export function emptyCase(icon = () => "") {
  return '<div class="case-placeholder"><span>' + icon("inbox") + '</span><h2>پرونده‌ای انتخاب نشده</h2><p>یک پرونده را از فهرست انتخاب کنید.</p></div>';
}

export function saveTicketButton(key, {esc, icon, isSaved}) {
  if (!isSaved || !key) return "";
  const saved = isSaved(key);
  if (saved === undefined) return "";
  return `<button type="button" class="case-save secondary" data-save-ticket="${esc(key)}" aria-pressed="${saved}" title="${saved ? "برداشتن از ذخیره‌شده‌ها" : "ذخیرهٔ تیکت"}">
      ${icon("bookmark")}<span>${saved ? "ذخیره شد" : "ذخیرهٔ تیکت"}</span></button>`;
}

export function renderTicket(ticket, detailTab, helpers) {
  if (!ticket) return emptyCase(helpers.icon);
  const { esc, badge, now, fa, jiraDetail, jiraLogPanel, outsideFilter, busyTicket,
    canWriteTicket = true, canReviewJira = canWriteTicket } = helpers;
  const source = ticket.jira ? jiraDetail?.(ticket.id) : null;
  const showLog = ticket.jira && Boolean(jiraLogPanel);
  const detailTabs = [...tabs];
  if (ticket.phase === "resolved") detailTabs.splice(3, 0, ["result", "نتیجه"]);
  if (showLog) detailTabs.push(["logs", "لاگ خطا"]);
  const activeTab = detailTabs.some(([id]) => id === detailTab) ? detailTab : "overview";
  const busy = Boolean(busyTicket?.(ticket.id));
  const [title, description, action, label] = nextAction(ticket);
  const canReview = canWriteTicket && (!ticket.jira || canReviewJira);
  const shortcuts = canWriteTicket ? secondaryActions(ticket, action, busy) : "";
  const remaining = ticket.phase === "waiting" && ticket.deadline
    ? `<small class="deadline">${fa(Math.max(0, Math.ceil((ticket.deadline - now()) / 60000)))} دقیقه تا تحویل به پشتیبان</small>`
    : "";
  return `
    <div class="detail-top desk-ticket-header">
      <button class="desk-back" type="button" data-back-to-queue>بازگشت به صف تیکت‌ها</button>
      <div class="case-toolbar"><div class="detail-meta"><span class="ticket-key">${esc(ticket.key)}</span>
        <span class="desk-status">ردپا ${badge(ticket)}</span>
        ${source?.data ? `<span class="desk-status">Jira <span class="badge">${esc(source.data.summary.status)}</span></span>` : ""}
        ${ticket.urgent ? '<span class="urgent">فوری</span>' : ""}</div>
        <div class="case-actions">${saveTicketButton(ticket.key, helpers)}
        <button type="button" class="cop-icon case-focus-toggle" data-case-focus aria-pressed="false" aria-label="حالت تمرکز" title="حالت تمرکز">
          <svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" aria-hidden="true"><path d="M9 4H4v5m11-5h5v5M4 15v5h5m11-5v5h-5"/><circle cx="12" cy="12" r="3"/></svg>
        </button>
      </div></div>
      <h2 tabindex="-1" id="active-ticket-title">${esc(source?.data?.summary.title ?? ticketTitle(ticket))}</h2>
      ${source?.data ? `<div class="actions">
        ${jiraOpenLink(source.data.browseUrl, esc)}
        ${jiraRefreshButton()}
      </div>` : ""}
    </div>
    <div class="detail-main desk-ticket-body">
      ${outsideFilter ? '<p class="desk-outside-filter">این پرونده با فیلتر فعلی در صف نمایش داده نمی‌شود. <button type="button" data-desk-reset>نمایش همهٔ تیکت‌ها</button></p>' : ""}
      <ol class="desk-workflow" aria-label="مراحل رسیدگی در ردپا">
        ${deskWorkflow(ticket).map(step => `<li class="desk-step ${step.state}"${step.state === "current" ? ' aria-current="step"' : ""}>${step.label}</li>`).join("")}
      </ol>
      <section class="desk-next${ticket.urgent ? " desk-next-urgent" : ""}" aria-labelledby="next-step-title" aria-busy="${busy}">
        <div><h3 tabindex="-1" id="next-step-title">${title}</h3><p>${description}</p>${remaining}
          ${busy ? '<small class="next-kicker" role="status">در حال انجام…</small>' : ""}</div>
        <div class="desk-next-actions">
          ${ticket.phase === "waiting" && ticket.jira
            ? '<button type="button" class="primary" data-tab="comments" data-next-tab>دیدن پاسخ‌ها</button>'
            : (action === "analyze" ? canReview : canWriteTicket) ? actionButton(action, label, "primary", busy) : ""}
          ${action !== "analyze" && canReview ? actionButton("analyze", "تحلیل با ردپا", "secondary", busy) : ""}
        </div>
        ${shortcuts ? `<div class="actions desk-secondary-actions">${shortcuts}</div>` : ""}
      </section>
      <section class="case-content" aria-label="جزئیات پرونده">
        <div class="case-tabs" role="group" aria-label="بخش‌های پرونده">
          ${detailTabs.map(([id, name]) => `<button type="button" data-tab="${id}" id="case-tab-${id}" aria-controls="desk-tab-content"
            class="${activeTab === id ? "active" : ""}" aria-pressed="${activeTab === id}">${name}</button>`).join("")}
        </div>
        <div id="desk-tab-content" class="case-tab-content" aria-labelledby="case-tab-${activeTab}">${activeTab === "logs" ? jiraLogPanel(ticket.id, source?.data?.projectType) : tabContent(ticket, activeTab, helpers, source)}</div>
      </section>
    </div>`;
}

function tabContent(ticket, tab, { esc, fa, date, evidenceCards, ticketResult, jiraMessage, jiraReview, reviewMessage,
  jiraCustomerMessage, jiraMessageSettings, canReviewJira, canWriteTicket = true }, source) {
  const jiraSourceStatus = () => source?.error
    ? jiraRefreshButton()
    : `<p class="notice" role="status">${esc(jiraMessage("detailLoading"))}</p>`;
  if (tab === "overview") {
    const fields = Object.entries(ticket.fields);
    return `<h3 class="section-title">شرح درخواست</h3>
      ${ticket.jira && !source?.data ? jiraSourceStatus() : `<p class="description">${esc(source?.data?.description ?? ticket.description) || "برای این تیکت شرحی ثبت نشده است."}</p>`}
      ${fields.length ? `<h3 class="section-title">اطلاعات دریافت‌شده</h3><dl class="case-fields">${fields.map(([id, value]) => `<div><dt>${esc(fieldLabels[id])}</dt><dd>${esc(value)}</dd></div>`).join("")}</dl>` : ""}`;
  }
  if (tab === "analysis") {
    const suggestions = ticket.suggestions ?? [];
    const evidence = suggestions.length ? suggestions.flatMap(s => s.evidence) : ticket.evidence;
    const review = ticket.jira ? jiraReview?.(ticket.id) : null;
    const analysis = review ? renderJiraReview(review, esc, reviewMessage) : `<h3 class="section-title">نتیجهٔ بررسی ردپا</h3>
      ${suggestions.length ? suggestions.map(s => `<p class="notice">${esc(s.text)}</p>`).join("")
        : ticket.routeSuggestion ? `<p class="notice">${esc(ticket.routeSuggestion)}</p>`
        : '<p class="empty">هنوز نتیجهٔ بررسی ثبت نشده است.</p>'}
      ${!ticket.humanStarted && ticket.missing.length ? `<h3 class="section-title">اطلاعات لازم برای بررسی</h3>
        <div class="missing">${ticket.missing.map(id => `<span>${esc(fieldLabels[id])}</span>`).join("")}</div>` : ""}
      <h3 class="section-title">سوابق و شواهد</h3>
      ${evidence.length ? evidenceCards(evidence) : '<p class="empty">شاهد مرتبطی برای نمایش وجود ندارد.</p>'}`;
    if (review?.supportLinks || !ticket.jira || !canReviewJira
        || source?.data?.projectType && !["service_desk", "software"].includes(source.data.projectType)) return analysis;
    const visibilityNote = source?.data?.projectType === "software"
      ? '<p class="notice">پیام‌های تکمیل اطلاعات برای همهٔ افراد دارای دسترسی به این تیکت در جیرا قابل مشاهده‌اند.</p>' : "";
    return analysis + visibilityNote + renderCustomerMessage(ticket, jiraCustomerMessage?.(ticket.id), esc, reviewMessage)
      + renderJiraMessageSettings(jiraMessageSettings?.(), esc, reviewMessage);
  }
  if (tab === "result") {
    const result = ticketResult?.(ticket.key);
    return result ? `<h3 class="section-title">علت ثبت‌شده</h3><p class="description">${esc(result.cause)}</p>
      <h3 class="section-title">اقدام انجام‌شده و نتیجه</h3><p class="description">${esc(result.solution)}</p>`
      : '<p class="empty">جزئیات نتیجه برای نمایش در دسترس نیست.</p>';
  }
  if (tab === "history") return ticket.events.length ? `<ol class="case-events">${[...ticket.events].reverse().map(e =>
    `<li><time>${date(e.at)}${e.kind === "human" ? " · اقدام انسانی" : ""}</time><p>${esc(e.text)}</p></li>`).join("")}</ol>`
    : '<p class="empty">رویدادی برای این پرونده ثبت نشده است.</p>';
  const messages = ticket.comments.length ? ticket.comments.map(c => `
    <article class="comment ${esc(c.kind)}">
      <div class="comment-head"><strong>${esc(c.author)}</strong><time>${date(c.at)}</time></div>
      <p>${esc(c.text)}</p>
      ${c.kind === "bot" ? `<small>${fa(c.evidenceIds.length)} شاهد</small>` : ""}
    </article>`).join("") : "";
  if (ticket.jira) {
    const replies = source?.data?.replies.map(c => `<article class="comment user">
      <div class="comment-head"><strong>${esc(c.author)}</strong><time>${date(c.created)}</time></div>
      <p>${esc(c.body)}</p></article>`).join("");
    return '<h3 class="section-title">پاسخ‌های درخواست‌کننده از جیرا</h3>'
      + (source?.data ? replies || '<p class="empty">هنوز پاسخی از درخواست‌کننده ثبت نشده است.</p>' : jiraSourceStatus())
      + (messages ? '<h3 class="section-title">درخواست‌های پیشنهادی ردپا</h3>' + messages : '');
  }
  return (messages || '<div class="empty">هنوز مکاتبه‌ای در ردپا ثبت نشده است.</div>') + (ticket.phase === "resolved" || !canWriteTicket ? ""
    : '<div class="comment-actions">' + actionButton("reply", "ثبت پاسخ درخواست‌کننده") + '</div>');
}

function renderCustomerMessage(ticket, customer, esc, message) {
  if (!customer) return "";
  const statuses = {
    REJECTED: "messageRejected", POSTING: "messagePosting", SENT: "messageSent",
    TRANSITIONING: "messageTransitioning", COMPLETE: "messageComplete", ABANDONED: "messageAbandoned"
  };
  const retry = customer.status === "SENT" || customer.status === "TRANSITIONING";
  const id = esc(ticket.id);
  return `<section class="jira-customer-message">
    <h3 class="section-title">${esc(message("customerMessage"))} · ${esc(message(customer.kind === "CLARIFICATION" ? "clarification" : "acknowledgement"))}</h3>
    <p>${esc(message("messageTarget"))} <bdi>${esc(customer.target)}</bdi></p>
    ${statuses[customer.status] ? `<p class="notice" role="status">${esc(message(statuses[customer.status]))}</p>` : ""}
    ${customer.token ? `<form class="jira-customer-message-form" data-ticket-id="${id}" data-token="${esc(customer.token)}">
      <label class="field">${esc(message("customerMessageText"))}<textarea name="body" required maxlength="4000" rows="4">${esc(customer.body)}</textarea></label>
      <button class="primary" type="submit">${esc(message("approveMessage"))}</button>
    </form>` : ""}
    ${customer.status === "POSTING" ? `<form class="jira-customer-message-form" data-ticket-id="${id}" data-reconcile>
      <p>پس از یک دقیقه، شناسهٔ کامنت ثبت‌شده در جیرا را وارد کنید. متن آن با پیام ارسالی تطبیق داده می‌شود و پیام دوباره ارسال نمی‌شود.</p>
      <label class="field">شناسهٔ کامنت عمومی<input name="commentId" inputmode="numeric" pattern="[0-9]{1,20}" required></label>
      <button class="secondary" type="submit">تطبیق کامنت ثبت‌شده</button>
    </form>` : ""}
    ${retry ? `<form class="jira-customer-message-form" data-ticket-id="${id}" data-retry-transition>
      <button class="secondary" type="submit">${esc(message("retryTransition"))}</button>
    </form>` : ""}
  </section>`;
}

function renderJiraMessageSettings(settings, esc, message) {
  return `<details class="jira-customer-message" ${settings ? "open" : ""}>
    <summary>${esc(message("messageSettings"))}</summary>
    ${settings ? `<form id="jira-message-settings-form">
      ${["acknowledgement", "clarification"].map(kind => `<fieldset>
        <legend>${esc(message(kind))}</legend>
        <label class="field">${esc(message("messageMode"))}<select name="${kind}Mode">
          <option value="MANUAL"${settings[kind].mode === "MANUAL" ? " selected" : ""}>${esc(message("messageManual"))}</option>
          <option value="AUTOMATIC"${settings[kind].mode === "AUTOMATIC" ? " selected" : ""}>${esc(message("messageAutomatic"))}</option>
        </select></label>
        <label class="field">${esc(message("messageTemplate"))}<textarea name="${kind}Template" required maxlength="4000" rows="3">${esc(settings[kind].template)}</textarea></label>
        ${kind === "clarification" ? `<small>${esc(message("missingQuestion"))}</small>` : ""}
      </fieldset>`).join("")}
      <button class="secondary" type="submit">${esc(message("saveMessageSettings"))}</button>
    </form>` : `<button type="button" class="secondary" data-action="load-jira-message-settings">${esc(message("messageSettingsLoad"))}</button>`}
  </details>`;
}

export function renderJiraReview(review, esc, message) {
  return `
    <h3 class="section-title">${esc(message("heading"))}</h3>
    <p class="description">${esc(review.summary)}</p>
    ${review.followUp ? `<h4>${esc(message("followUp"))}</h4><p class="description">${esc(review.followUp)}</p>` : ""}
    <section class="similar-cases">
      <h4>${esc(message(review.supportLinks ? "supportLinks" : "similar"))}</h4>
      ${review.similar.length ? `<ul class="similar-case-list">${review.similar.map(match => `
        <li class="similar-case">
          <div class="similar-case-head"><div class="similar-case-label">
            <bdi class="ticket-key">${esc(match.key)}</bdi>${match.title ? `<strong>${esc(match.title)}</strong>` : ""}
            ${match.status ? `<span class="similar-case-status">${esc(match.status)}</span>` : ""}
          </div>${/^https?:\/\//i.test(match.url ?? "") ? `<a class="similar-case-link" href="${esc(match.url)}" target="_blank"
            rel="noopener noreferrer" aria-label="مشاهدهٔ ${esc(match.key)} در Jira">${ticketIcon("external")}مشاهده در Jira</a>` : ""}</div>
          ${match.reason ? `<p>${esc(match.reason)}</p>` : ""}
          ${match.resolution ? `<div class="similar-case-resolution"><span>راهکار ثبت‌شده</span><p>${esc(match.resolution)}</p></div>` : ""}
        </li>`).join("")}</ul>`
          : `<p class="empty">${esc(message(review.supportLinks ? "supportLinksEmpty" : "empty"))}</p>`}
    </section>`;
}
