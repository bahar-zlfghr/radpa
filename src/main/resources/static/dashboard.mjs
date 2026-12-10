import { dashboardQueue, nextAction, ticketTitle } from "./desk.mjs";
import { hasPermission } from "./access.mjs";

const queues = [
  ["attention", "نیازمند اقدام", "inbox", "teal"],
  ["waiting", "منتظر پاسخ", "clock", "gold"],
  ["handling", "در حال رسیدگی", "activity", "blue"],
  ["resolved", "بسته‌شده", "check", "green"],
];

export function renderDashboard(tickets, { esc, fa, badge, icon, identity, knowledge = [] }) {
  if (!hasPermission(identity, 'TICKETS_READ')) {
    const manageAccess = hasPermission(identity, 'USERS_MANAGE') || hasPermission(identity, 'ROLES_MANAGE');
    const manageSettings = hasPermission(identity, 'SETTINGS_MANAGE');
    return `<section class="panel"><h2>دسترسی‌های حساب شما</h2><p>امکانات موجود بر اساس مجوزهای نقش‌های فعلی نمایش داده می‌شوند.</p><div class="actions">
      ${manageAccess ? `<button type="button" class="secondary" data-nav="users">مدیریت دسترسی ${icon('arrow')}</button>` : ''}
      ${manageSettings ? `<button type="button" class="secondary" data-nav="settings">تنظیمات سامانه ${icon('arrow')}</button>` : ''}
      ${!manageAccess && !manageSettings ? '<p>در حال حاضر مجوزی برای مشاهدهٔ بخش‌های کاری به این حساب اختصاص داده نشده است.</p>' : ''}
    </div></section>`;
  }
  if (hasPermission(identity, 'KNOWLEDGE_REVIEW') && !hasPermission(identity, 'SETTINGS_MANAGE')) {
    const pending = knowledge.filter(item => !item.verified && !item.originId).length;
    const verified = knowledge.filter(item => item.verified).length;
    return `
      <section class="dashboard-hero"><div>
        <h2>بازبینی دانش پشتیبانی</h2>
        <p>${fa(pending)} سابقه برای بررسی و ${fa(verified)} دانش تأییدشده در دسترس است.</p>
        <button type="button" class="hero-button" data-nav="knowledge">رفتن به دانش پشتیبانی ${icon("arrow")}</button>
      </div><div class="hero-art" aria-hidden="true"><div class="hero-tile hero-tile-front">${icon("book")}<span>${icon("check")}</span></div></div></section>
      <section class="dashboard-metrics" aria-label="خلاصهٔ دانش">
        <article class="dashboard-metric"><span class="metric-icon gold">${icon("book")}</span><span class="metric-label">نیازمند بازبینی</span><strong>${fa(pending)}</strong></article>
        <article class="dashboard-metric"><span class="metric-icon green">${icon("check")}</span><span class="metric-label">دانش تأییدشده</span><strong>${fa(verified)}</strong></article>
        <button type="button" class="dashboard-metric" data-nav="evaluation"><span class="metric-icon blue">${icon("activity")}</span><span class="metric-label">ارزیابی دانش</span><strong>مشاهده</strong></button>
      </section>`;
  }
  if (hasPermission(identity, 'JIRA_PUBLISH') && !hasPermission(identity, 'SETTINGS_MANAGE')) {
    return `
      <section class="dashboard-hero"><div>
        <h2>ثبت خلاصهٔ لاگ در Jira</h2>
        <p>تیکت را در میز باز کنید و از بخش «لاگ خطا» خلاصه را روی همان تیکت ثبت کنید.</p>
        <button type="button" class="hero-button" data-nav="inbox">رفتن به میز تیکت‌ها ${icon("arrow")}</button>
      </div><div class="hero-art" aria-hidden="true"><div class="hero-tile hero-tile-front">${icon("link")}<span>${icon("check")}</span></div></div></section>
      `;
  }
  const counts = Object.fromEntries(queues.map(([key]) =>
    [key, tickets.filter(ticket => dashboardQueue(ticket) === key).length]));
  const actionable = tickets.filter(ticket => dashboardQueue(ticket) === "attention")
    .sort((a, b) => Number(b.urgent) - Number(a.urgent) || b.createdAt - a.createdAt);
  const first = actionable[0];
  return `
      ${hasPermission(identity, 'USERS_MANAGE') || hasPermission(identity, 'ROLES_MANAGE') || hasPermission(identity, 'SETTINGS_MANAGE') ? `<section class="panel"><div class="row-meta"><div><h2>مدیریت سامانه</h2><p>امکانات مدیریت بر اساس مجوزهای حساب فعلی نمایش داده می‌شوند.</p></div><div class="actions">${hasPermission(identity, 'USERS_MANAGE') || hasPermission(identity, 'ROLES_MANAGE') ? `<button type="button" class="secondary" data-nav="users">مدیریت دسترسی ${icon("arrow")}</button>` : ""}${hasPermission(identity, 'SETTINGS_MANAGE') ? `<button type="button" class="secondary" data-nav="settings">تنظیمات سامانه ${icon("arrow")}</button>` : ""}</div></div></section>` : ""}
      <section class="dashboard-hero">
      <div>
        <h2>${first ? "رسیدگی را از صف اقدام شروع کنید" : "صف اقدام آمادهٔ بررسی است"}</h2>
        <p>${first ? `${fa(actionable.length)} تیکت برای بررسی و پیگیری در صف اقدام است.`
          : "در حال حاضر تیکتی در صف اقدام نیست. وضعیت بقیهٔ پرونده‌ها در دسترس است."}</p>
        <button type="button" class="hero-button" ${first ? `data-ticket="${esc(first.id)}"` : 'data-nav="inbox"'}>
          ${first ? "باز کردن اولین تیکت" : "باز کردن میز تیکت‌ها"} ${icon("arrow")}
        </button>
      </div>
      <div class="hero-art" aria-hidden="true">
        <div class="hero-orbit"></div><div class="hero-tile hero-tile-back">${icon("activity")}</div>
        <div class="hero-tile hero-tile-front">${icon("inbox")}<span>${icon("check")}</span></div>
      </div>
    </section>
    <section class="dashboard-metrics" aria-label="خلاصهٔ تیکت‌ها">
      ${queues.map(([key, label, symbol, tone]) => `
        <button type="button" class="dashboard-metric" data-queue="${key}">
          <span class="metric-icon ${tone}">${icon(symbol)}</span>
          <span class="metric-label">${label}</span>
          <strong>${fa(counts[key])}</strong>
          <span class="metric-arrow">${icon("arrow")}</span>
        </button>`).join("")}
    </section>
    <div class="dashboard-grid">
      <section class="dash-card" aria-labelledby="attention-title">
        <header><div><h2 id="attention-title">تیکت‌های نیازمند اقدام</h2><p>تیکت‌های فوری در اولویت‌اند.</p></div>
          <button type="button" class="dash-text-button" data-queue="attention">دیدن صف ${icon("arrow")}</button></header>
        ${actionable.length ? `<ul class="dashboard-list">${actionable.slice(0, 5).map(ticket => `
          <li><button type="button" data-ticket="${esc(ticket.id)}">
            <span class="dash-row-icon">${icon(ticket.urgent ? "alert" : "inbox")}</span>
            <span class="dash-row-text"><strong>${esc(ticketTitle(ticket))}</strong>
              <span><bdi>${esc(ticket.key)}</bdi> · ${esc(nextAction(ticket)[0])}</span></span>
            ${ticket.urgent ? '<span class="urgent">فوری</span>' : badge(ticket)}
          </button></li>`).join("")}</ul>` : '<p class="empty">فعلاً تیکتی در این صف نیست.</p>'}
      </section>
      <section class="dash-card dashboard-flow" aria-labelledby="flow-title">
        <header><div><h2 id="flow-title">وضعیت صف‌ها</h2><p>${fa(tickets.length)} تیکت در ردپا</p></div></header>
        ${queues.map(([key, label, , tone]) => `
          <button type="button" data-queue="${key}" class="flow-row">
            <span>${label}<strong>${fa(counts[key])}</strong></span>
            <span class="flow-track"><span class="${tone}" style="width:${tickets.length ? (counts[key] / tickets.length * 100).toFixed(2) : 0}%"></span></span>
          </button>`).join("")}
      </section>
    </div>`;
}
