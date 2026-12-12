import {hasPermission, roleIdPattern} from "./access.mjs";
import {searchText} from "./desk.mjs";

const permissionGroups = [
    ["رسیدگی به تیکت‌ها", ["TICKETS_READ", "TICKETS_WRITE"]],
    ["دانش و ارزیابی", ["KNOWLEDGE_REVIEW", "EVALUATIONS_MANAGE"]],
    ["اتصال به Jira", ["JIRA_READ", "JIRA_PUBLISH"]],
    ["مدیریت سامانه", ["USERS_MANAGE", "ROLES_MANAGE", "SETTINGS_MANAGE", "PROCESSING_READ"]],
];
const refreshIcon = '<svg class="refresh-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M20 7v4h-4M4 17v-4h4"/><path d="M19.9 11a8 8 0 0 0-14.5-3.6M4.1 13a8 8 0 0 0 14.5 3.6"/></svg>';

export function accessRows(rows, selection, query, esc, fa) {
    const term = searchText(query);
    const filtered = rows.filter(row => searchText([row.title, row.key, row.subtitle].join(" ")).includes(term));
    if (!filtered.length) return '<p class="access-list-empty">' + (term ? "نتیجه‌ای پیدا نشد." : "هنوز موردی ثبت نشده.") + '</p>';
    return '<ul class="access-directory-rows">' + filtered.map(row => `<li><button type="button" class="access-person" data-access-select="${esc(row.key)}" aria-pressed="${row.key === selection}">
        <span class="access-avatar" aria-hidden="true">${esc(row.title.slice(0, 1).toUpperCase())}</span>
        <span class="access-person-text"><strong><bdi>${esc(row.title)}</bdi></strong><small>${esc(row.subtitle || (row.count ? fa(row.count) + " مجوز" : "بدون مجوز"))}</small></span>
    </button></li>`).join("") + '</ul>';
}

function option(name, key, title, checked, esc) {
    return `<label class="access-option"><input type="checkbox" name="${name}" value="${esc(key)}"${checked ? " checked" : ""}><span>${esc(title)}</span></label>`;
}

function membership(roles, selected, esc) {
    return `<fieldset class="access-fields"><legend>نقش‌های کاربر</legend><div class="access-options">${roles.map(role =>
        option("roles", role.id, role.name, selected.includes(role.id), esc)).join("")}</div></fieldset>`;
}

function permissionsGrid(permissions, selected, esc) {
    const grouped = new Set(permissionGroups.flatMap(([, ids]) => ids));
    const additional = permissions.filter(permission => !grouped.has(permission.key)).map(permission => permission.key);
    const groups = additional.length ? [...permissionGroups, ["سایر مجوزها", additional]] : permissionGroups;
    return `<div class="access-permission-grid">${groups.map(([title, ids]) => {
        const group = permissions.filter(permission => ids.includes(permission.key));
        if (!group.length) return "";
        return `<fieldset class="access-fields"><legend>${title}</legend><div class="access-options">${group.map(permission =>
            option("permissions", permission.key, permission.label, selected.includes(permission.key), esc)).join("")}</div></fieldset>`;
    }).join("")}</div>`;
}

function editorHeader(title, subtitle, esc, creating = false) {
    return `<header class="access-inspector-head">
        <div><h2 tabindex="-1" id="access-editor-title">${esc(title)}</h2>${subtitle ? `<p><bdi>${esc(subtitle)}</bdi></p>` : ""}</div>
        ${creating ? '<button type="button" class="secondary" data-access-cancel>انصراف</button>' : ""}
    </header>`;
}

function userEditor({user, creating, roles, identity, esc}) {
    if (creating) return editorHeader("کاربر تازه", "", esc, true) + `
        <form id="user-create-form" class="access-editor-form">
          <div class="access-inputs">
            <label class="field" for="user-username">نام کاربری
              <input id="user-username" name="username" dir="ltr" required minlength="3" maxlength="160" pattern="[A-Za-z0-9._@\\-]+" autocomplete="off" spellcheck="false">
            </label>
            <label class="field" for="user-password">رمز عبور اولیه
              <input id="user-password" name="password" dir="ltr" type="password" required minlength="12" maxlength="72" autocomplete="new-password" aria-describedby="user-password-hint">
              <small id="user-password-hint">۱۲ نویسه یا بیشتر، حداکثر ۷۲ بایت UTF-8.</small>
            </label>
          </div>${membership(roles, [], esc)}
          <footer class="access-editor-actions"><button class="primary" type="submit">ساخت کاربر</button></footer>
        </form>`;
    if (!user) return '<p class="access-inspector-empty">برای دیدن دسترسی‌ها یک کاربر انتخاب کنید.</p>';
    const ownAccount = user.username === identity.username;
    const assigned = user.roles || (user.role ? [user.role] : []);
    const audit = `<dl class="access-audit"><div><dt>ایجاد توسط</dt><dd>${esc(user.createdBy || "سامانه")}</dd></div><div>
        <dt>آخرین تغییر توسط</dt><dd>${esc(user.updatedBy || "سامانه")}</dd></div></dl>`;
    return editorHeader(user.username, ownAccount ? "حساب شما" : "دسترسی‌های کاربر", esc)
        + (ownAccount ? `<div class="access-locked"><p>نقش حساب فعال از همین حساب قابل تغییر نیست.</p>
            <div class="user-role-badges">${assigned.map(id => `<span class="badge">${esc(roles.find(role => role.id === id)?.name ?? id)}</span>`).join("")}</div>${audit}</div>`
            : `<form class="user-role-form access-editor-form" data-username="${esc(user.username)}">
                ${membership(roles, assigned, esc)}${audit}
                <footer class="access-editor-actions"><button class="primary" type="submit">ذخیرهٔ نقش‌ها</button></footer>
              </form>`);
}

function roleEditor({role, creating, permissions, esc}) {
    if (!role && !creating) return '<p class="access-inspector-empty">برای دیدن مجوزها یک نقش انتخاب کنید.</p>';
    const nameField = `<label class="field" for="role-name">نام نمایشی
        <input id="role-name" name="name" required maxlength="160" value="${esc(role?.name ?? "")}"></label>`;
    if (creating) return editorHeader("نقش تازه", "", esc, true) + `
        <form id="role-create-form" class="access-editor-form">
          <div class="access-inputs"><label class="field" for="role-id">شناسهٔ سیستمی
            <input id="role-id" name="id" required dir="ltr" spellcheck="false" minlength="3" maxlength="80" pattern="${roleIdPattern}" placeholder="SUPPORT_LEAD"></label>${nameField}</div>
          ${permissionsGrid(permissions, [], esc)}
          <footer class="access-editor-actions"><button type="submit" class="primary">افزودن نقش</button></footer>
        </form>`;
    if (role.id === "SYSTEM_ADMIN") return editorHeader(role.name, role.id, esc)
        + '<p class="access-locked">این نقش پایه برای حفظ دسترسی مدیریتی سامانه قفل است.</p>';
    return editorHeader(role.name, role.id, esc) + `
        <form class="role-edit-form access-editor-form" data-role-id="${esc(role.id)}">
          ${nameField}${permissionsGrid(permissions, role.permissions || [], esc)}
          <footer class="access-editor-actions"><button type="submit" class="primary">ذخیرهٔ نقش</button></footer>
        </form>`;
}

export function accessDirectory({screen, users, roles, permissions, identity, esc, fa, icon}) {
    const managesUsers = hasPermission(identity, "USERS_MANAGE");
    const managesRoles = hasPermission(identity, "ROLES_MANAGE");
    const tab = managesRoles && (!managesUsers || screen.tab === "roles") ? "roles" : "users";
    const isUsers = tab === "users";
    const creating = screen.creating && (!isUsers || identity.loginMode !== "oidc");
    const rows = isUsers ? users.map(user => ({
        key: user.username, title: user.username,
        subtitle: user.username === identity.username ? "حساب شما" : (user.roles ?? [user.role]).filter(Boolean)
            .map(id => roles.find(role => role.id === id)?.name ?? id).join("، ") || "بدون نقش",
    })) : roles.map(role => ({key: role.id, title: role.name, count: role.permissions?.length,
        subtitle: role.id === "SYSTEM_ADMIN" ? "نقش پایه" : ""}));
    const key = creating ? null : rows.find(row => row.key === screen.selected)?.key ?? rows[0]?.key;
    const header = isUsers ? "کاربران" : "نقش‌ها";
    const tabs = managesUsers && managesRoles ? `<div class="access-switch" role="group" aria-label="مدیریت دسترسی">
        ${[["users", "کاربران"], ["roles", "نقش‌ها"]].map(([value, name]) =>
            `<button type="button" data-access-tab="${value}" aria-pressed="${value === tab}">${name}</button>`).join("")}
        </div>` : "";
    const editor = isUsers
        ? userEditor({user: users.find(user => user.username === key), creating, roles, identity, esc})
        : roleEditor({role: roles.find(role => role.id === key), creating, permissions, esc});
    return `<div class="access-directory">
      <div class="access-directory-toolbar">${tabs}<button class="secondary access-reload" type="button" ${isUsers ? "data-users-refresh" : "data-roles-refresh"}
        aria-label="تازه‌سازی فهرست ${header}" title="تازه‌سازی فهرست ${header}">${refreshIcon}</button></div>
      <div class="access-directory-grid">
        <section class="access-directory-list" aria-label="فهرست ${header}">
          <header><span>${fa(rows.length)} ${header}</span>${!isUsers || identity.loginMode !== "oidc" ? `<button type="button" class="secondary" data-access-add>
            ${icon("plus")}${isUsers ? "کاربر تازه" : "نقش تازه"}</button>` : ""}</header>
          <label class="access-search" for="access-query">${icon("search")}<span class="visually-hidden">جست‌وجو در ${header}</span>
            <input type="search" id="access-query" placeholder="جست‌وجو" value="${esc(screen.query)}" autocomplete="off"></label>
          <div id="access-items">${accessRows(rows, key, screen.query, esc, fa)}</div>
        </section>
        <section class="access-inspector" aria-label="${isUsers ? "جزئیات کاربر" : "جزئیات نقش"}">${editor}</section>
      </div>
    </div>`;
}
