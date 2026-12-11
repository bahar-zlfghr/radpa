// Admin view: "وضعیت و پایداری سیستم".
// Reads only existing read endpoints; each probe fails on its own without breaking the page.
import {hasPermission} from "./access.mjs";

const samples = 5;

async function probe(api) {
    const times = [];
    let failures = 0;
    for (let i = 0; i < samples; i++) {
        const started = performance.now();
        try {
            await api("GET", "/health");
            times.push(performance.now() - started);
        } catch {
            failures++;
        }
    }
    const sorted = [...times].sort((a, b) => a - b);
    return {
        ok: samples - failures,
        total: samples,
        median: sorted.length ? sorted[Math.floor(sorted.length / 2)] : null,
        worst: sorted.length ? sorted.at(-1) : null,
    };
}

const settle = promise => promise.then(value => ({value}), error => ({error: error?.message || "در دسترس نیست"}));

export async function loadSystem(api, identity) {
    const can = permission => hasPermission(identity, permission);
    const [health, version, ai, jira, roles, permissions, users, stability] = await Promise.all([
        settle(api("GET", "/health")),
        settle(api("GET", "/version")),
        can("SETTINGS_MANAGE") ? settle(api("GET", "/ai/status")) : null,
        can("JIRA_READ") ? settle(api("GET", "/integrations/jira/status")) : null,
        can("ROLES_MANAGE") || can("USERS_MANAGE") ? settle(api("GET", "/admin/roles")) : null,
        can("ROLES_MANAGE") ? settle(api("GET", "/admin/permissions")) : null,
        can("USERS_MANAGE") ? settle(api("GET", "/admin/users")) : null,
        probe(api),
    ]);
    return {health, version, ai, jira, roles, permissions, users, stability, checkedAt: Date.now()};
}

function tile(label, tone, value, hint) {
    return '<article class="sys-tile" data-tone="' + tone + '"><span class="sys-dot" aria-hidden="true"></span>'
        + '<div><h3>' + label + "</h3><strong>" + value + "</strong><p>" + hint + "</p></div></article>";
}

function jiraConnection(config, {esc, icon, jiraStatus, intakeEnabled}) {
    const status = jiraStatus.data ?? config?.value;
    const error = jiraStatus.error || config?.error;
    const verified = !error && Boolean(jiraStatus.verifiedAt && status?.reachable);
    const tone = verified ? "good" : error ? "bad" : "neutral";
    const message = jiraStatus.pending ? "در حال بررسی" : verified ? "متصل" : error ? "بررسی ناموفق" : status?.configured ? "آمادهٔ بررسی" : "تنظیم نشده";
    return `<section class="connection-card" aria-labelledby="jira-connection-title">
        <div class="connection-head"><span class="settings-link-icon">${icon("link")}</span>
          <div><h2 id="jira-connection-title">اتصال Jira</h2><p>وضعیت اتصال و تنظیم‌های مربوط به دریافت و ثبت شواهد</p></div>
          <span class="connection-state" data-tone="${tone}" role="status">${message}</span>
        </div>
        ${status ? `<dl class="connection-facts">
          <div><dt>میز Jira</dt><dd>${intakeEnabled ? "فعال" : "غیرفعال"}</dd></div>
          <div><dt>ثبت شواهد</dt><dd>${status.internalCommentsConfigured ? "پیکربندی شده" : "پیکربندی نشده"}</dd></div>
          <div><dt>خلاصهٔ لاگ</dt><dd>${status.logAutomatic ? "خودکار" : "دستی"}</dd></div>
        </dl>` : ""}
        <div class="connection-footer">
          ${error ? `<p class="form-error">${esc(error)}</p>` : verified ? '<p>خواندن آزمایشی از Jira موفق بود.</p>' : ''}
          <button type="button" class="secondary" data-action="jira-status-check" ${jiraStatus.pending ? "disabled" : ""}>${jiraStatus.pending ? "در حال بررسی…" : "بررسی اتصال"}</button>
        </div>
    </section>`;
}

export function systemView(data, {esc, fa, icon, identity, jiraStatus = {}, intakeEnabled = false}) {
    if (!data) return '<section class="sys-loading" role="status"><span class="sys-spinner" aria-hidden="true"></span>در حال بررسی سرویس‌ها…</section>';
    const {health, version, ai, jira, roles, permissions, users, stability} = data;
    const ms = value => value == null ? "—" : fa(Math.round(value)) + " میلی‌ثانیه";
    const up = health?.value?.status === "UP";
    const stable = stability.ok === stability.total && (stability.worst ?? 9e9) < 1500;
    const tiles = [
        tile("سرویس ردپا", up ? "good" : "bad", up ? "در دسترس" : "پاسخ نمی‌دهد",
            up ? "جاوا " + fa(health.value.java) + " · " + esc(health.value.storage) : esc(health?.error || "")),
        tile("پایداری پاسخ", stable ? "good" : stability.ok ? "warn" : "bad",
            fa(stability.ok) + " از " + fa(stability.total) + " درخواست موفق",
            "میانه " + ms(stability.median) + " · کندترین " + ms(stability.worst)),
        ai ? tile("دستیار هوش مصنوعی", ai.value?.enabled && ai.value?.keyConfigured ? "good" : "warn",
            ai.value?.enabled ? (ai.value.keyConfigured ? "فعال" : "کلید تنظیم نشده") : ai.error ? "بررسی نشد" : "غیرفعال",
            ai.value ? (ai.value.jiraTriageConfigured ? "پیش‌نویس از سوابق Jira" : "فقط آماده‌سازی") : esc(ai.error)) : "",
        tile("نسخهٔ در حال اجرا", version.value ? "neutral" : "warn",
            version.value ? '<bdi dir="ltr">' + esc(version.value.version) + "</bdi>" : "نامشخص",
            version.value ? 'بازبینی <bdi dir="ltr">' + esc(String(version.value.revision || "").slice(0, 10)) + "</bdi>" : esc(version.error || "")),
    ].join("");

    const roleList = roles?.value || [];
    const permissionList = permissions?.value || [];
    const matrix = roleList.length && permissionList.length
        ? '<div class="sys-matrix" role="region" aria-label="دسترسی هر نقش" tabindex="0"><table><thead><tr><th scope="col">دسترسی</th>'
            + roleList.map(role => '<th scope="col">' + esc(role.name) + "</th>").join("") + "</tr></thead><tbody>"
            + permissionList.map(permission => "<tr><th scope=\"row\">" + esc(permission.label) + "</th>"
                + roleList.map(role => "<td>" + ((role.permissions || []).includes(permission.key)
                    ? '<span class="sys-yes" aria-label="دارد">●</span>' : '<span class="sys-no" aria-label="ندارد">·</span>') + "</td>").join("") + "</tr>").join("")
            + "</tbody></table></div>"
        : '<p class="empty">برای دیدن جدول دسترسی‌ها مجوز مدیریت نقش لازم است.</p>';

    const userList = users?.value || [];
    const roleName = id => roleList.find(role => role.id === id)?.name || id;
    const people = userList.length ? '<ul class="sys-users">' + userList.map(user => '<li><span class="sys-avatar" aria-hidden="true">'
        + esc((user.username || "?").slice(0, 1).toUpperCase()) + '</span><div><strong><bdi>' + esc(user.username) + "</bdi></strong><span>"
        + esc((user.roles || [user.role]).filter(Boolean).map(roleName).join("، ") || "بدون نقش") + "</span></div></li>").join("") + "</ul>"
        : '<p class="empty">' + (users ? "حساب محلی‌ای ثبت نشده است." : "برای دیدن کاربران مجوز مدیریت کاربران لازم است.") + "</p>";

    return '<div class="sys-head"><p>آخرین بررسی ' + new Intl.DateTimeFormat("fa-IR", {hour: "2-digit", minute: "2-digit", second: "2-digit"}).format(new Date(data.checkedAt))
        + '</p><button type="button" class="secondary" data-system-refresh>بررسی دوباره</button></div>'
        + '<section class="sys-tiles" aria-label="وضعیت سرویس‌ها">' + tiles + "</section>"
        + (jira ? jiraConnection(jira, {esc, icon, jiraStatus, intakeEnabled}) : "")
        + '<div class="sys-grid"><section class="panel"><h2>دسترسی‌های سیستم</h2><p>هر نقش به کدام بخش دسترسی دارد.</p>' + matrix + "</section>"
        + '<section class="panel"><div class="row-meta"><div><h2>کاربران</h2><p>' + fa(userList.length) + " حساب</p></div>"
        + (hasPermission(identity, "USERS_MANAGE") ? '<button type="button" class="secondary" data-nav="users">مدیریت کاربران</button>' : "") + "</div>" + people + "</section></div>";
}
