import { dashboardQueue, nextAction } from "./desk.mjs";

const queues = [
  ["attention", "نیازمند اقدام", "inbox", "teal"],
  ["waiting", "منتظر پاسخ", "clock", "gold"],
  ["handling", "در حال رسیدگی", "activity", "blue"],
  ["resolved", "بسته‌شده", "check", "green"],
];

export function renderDashboard(tickets, { esc, fa, badge, icon }) {
  const counts = Object.fromEntries(queues.map(([key]) =>
    [key, tickets.filter(ticket => dashboardQueue(ticket) === key).length]));
  const actionable = tickets.filter(ticket => dashboardQueue(ticket) === "attention")
    .sort((a, b) => Number(b.urgent) - Number(a.urgent) || b.createdAt - a.createdAt);
  const first = actionable[0];
  return `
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
            <span class="dash-row-text"><strong>${esc(ticket.title)}</strong>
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
