import { dashboardQueue, nextAction, ticketTitle } from "./desk.mjs";
import { hasPermission } from "./access.mjs";

const queues = [
  ["attention", "نیازمند اقدام", "inbox", "teal"],
  ["waiting", "منتظر پاسخ", "clock", "gold"],
  ["handling", "در حال رسیدگی", "activity", "blue"],
  ["resolved", "بسته‌شده", "check", "green"],
];

export function renderDashboard(tickets, { esc, fa, badge, icon, identity, knowledge = [], reminders = {today: 0, overdue: 0}, reminderItems = null, greeting = "" }) {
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
  const openReminders = reminderItems?.filter(item => !item.done).slice(0, 3);
  const canManageAccess = hasPermission(identity, 'USERS_MANAGE') || hasPermission(identity, 'ROLES_MANAGE');
  const canManageSettings = hasPermission(identity, 'SETTINGS_MANAGE');
  const adminLinks = [
    ...(canManageAccess ? [["users", "users", "کاربران و نقش‌ها"]] : []),
    ...(canManageSettings ? [["settings", "settings", "تنظیمات"]] : []),
    ...(canManageAccess || canManageSettings ? [["system", "pulse", "وضعیت سیستم"]] : []),
  ];
  return `
      ${homeHero(actionable, {esc, fa, icon, reminders, greeting})}
    <div class="dashboard-grid">
      <section class="dash-card" aria-labelledby="attention-title">
        <header><h2 id="attention-title">نیازمند توجه</h2>
          <button type="button" class="dash-text-button" data-queue="attention">${fa(actionable.length)} پرونده ${icon("arrow")}</button></header>
        ${actionable.length ? `<ul class="dashboard-list">${actionable.slice(0, 3).map(ticket => `
          <li><button type="button" data-ticket="${esc(ticket.id)}">
            <span class="dash-row-icon">${icon(ticket.urgent ? "alert" : "inbox")}</span>
            <span class="dash-row-text"><strong>${esc(ticketTitle(ticket))}</strong>
              <span><bdi>${esc(ticket.key)}</bdi> · ${esc(nextAction(ticket)[0])}</span></span>
            ${ticket.urgent ? '<span class="urgent">فوری</span>' : badge(ticket)}
          </button></li>`).join("")}</ul>` : '<p class="empty">فعلاً درخواستی در این صف نیست.</p>'}
      </section>
      ${openReminders ? `<section class="dash-card" aria-labelledby="home-day">
        <header><h2 id="home-day">روز کاری من</h2>
          <button type="button" class="dash-text-button" data-nav="reminders">یادآورها ${icon("arrow")}</button></header>
        ${openReminders.length ? `<ul class="dashboard-list home-reminders">${openReminders.map(item =>
          `<li><span class="dash-row-icon">${icon("bell")}</span><span class="dash-row-text"><strong>${esc(item.title)}</strong>
            ${item.ticketKey ? `<span><bdi>${esc(item.ticketKey)}</bdi></span>` : ""}</span></li>`).join("")}</ul>`
          : '<p class="empty">یادآور بازی ندارید.</p>'}
      </section>` : ""}
    </div>
    <details class="home-queue-summary">
      <summary>وضعیت صف‌ها</summary>
    <section class="dashboard-metrics" aria-label="خلاصهٔ درخواست‌ها">
      ${queues.map(([key, label, symbol, tone]) => `
        <button type="button" class="dashboard-metric" data-queue="${key}">
          <span class="metric-icon ${tone}">${icon(symbol)}</span>
          <span class="metric-label">${label}</span>
          <strong>${fa(counts[key])}</strong>
          <span class="metric-arrow">${icon("arrow")}</span>
        </button>`).join("")}
    </section>
      <section class="dash-card dashboard-flow" aria-labelledby="flow-title">
        <header><div><h2 id="flow-title">وضعیت صف‌ها</h2><p>${fa(tickets.length)} درخواست در ردپا</p></div></header>
        ${queues.map(([key, label, , tone]) => `
          <button type="button" data-queue="${key}" class="flow-row">
            <span>${label}<strong>${fa(counts[key])}</strong></span>
            <span class="flow-track"><span class="${tone}" style="width:${tickets.length ? (counts[key] / tickets.length * 100).toFixed(2) : 0}%"></span></span>
          </button>`).join("")}
      </section>
    </details>
    ${adminLinks.length ? `<section class="home-admin" aria-labelledby="home-admin-heading">
      <h2 id="home-admin-heading">مدیریت سامانه</h2>
      <div class="home-admin-links">${adminLinks.map(([view, symbol, label]) => `<button type="button" data-nav="${view}">
        <span class="settings-link-icon">${icon(symbol)}</span><strong>${label}</strong>${icon("arrow")}
      </button>`).join("")}</div>
    </section>` : ""}`;
}

// Home hero: one sentence on what is waiting, a quiet search and four shortcuts.
function homeHero(actionable, { esc, fa, icon, reminders, greeting }) {
  const urgent = actionable.filter(ticket => ticket.urgent).length;
  const parts = [
    urgent ? `<b class="home-urgent">${fa(urgent)} فوری</b>` : "",
    reminders.today ? `${fa(reminders.today)} مورد سررسید امروز` : "",
    reminders.overdue ? `${fa(reminders.overdue)} مورد با موعد گذشته` : "",
  ].filter(Boolean);
  const shortcut = (attributes, symbol, label, hint) =>
    `<button type="button" class="home-shortcut" ${attributes}><span class="home-shortcut-icon">${icon(symbol)}</span><strong>${label}</strong><span>${hint}</span></button>`;
  return `
    <section class="home-hero" aria-labelledby="home-title">
      <p class="home-date">${esc(greeting)}</p>
      <h2 id="home-title">${actionable.length ? `${fa(actionable.length)} درخواست در انتظار اقدام شماست` : "درخواستی منتظر اقدام شما نیست"}</h2>
      ${parts.length ? `<p class="home-sub">${parts.join("، ")}</p>` : ""}
      <button class="home-search" type="button" data-spot-open aria-keyshortcuts="Control+k">
        ${icon("search")}<span>جست‌وجو در پرونده‌ها، دانش و یادداشت‌ها…</span><kbd>Ctrl K</kbd>
      </button>
      <nav class="home-shortcuts" aria-label="دسترسی سریع">
        ${shortcut('data-nav="notes"', "note", "یادداشت‌ها", "نکته‌های شما")}
        ${shortcut('data-nav="reminders"', "bell", "یادآورها", reminders.today ? `${fa(reminders.today)} مورد امروز` : "پیگیری‌ها")}
        ${shortcut('data-nav="saved"', "bookmark", "ذخیره‌شده‌ها", "درخواست‌های دم دست")}
        ${shortcut('data-cop-open', "spark", "دستیار", "Ctrl J")}
      </nav>
    </section>`;
}
