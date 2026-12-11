// Feature registry: a new section of Radpa is one entry here.
// The sidebar, routing and permission checks read this list, so adding a feature
// never requires editing the shell layout. A feature can be switched off with a
// flag from the server (state.features) or locally (localStorage "radpa:flags").
import {hasPermission} from "./access.mjs";

export const featureGroups = Object.freeze({
    personal: "میز کار من",
    admin: "مدیریت",
});

export const features = Object.freeze([
    {id: "notes", group: "personal", label: "یادداشت‌ها", icon: "note",
        title: "یادداشت‌ها", description: "نکته‌هایی که برای خودتان نگه می‌دارید؛ فقط روی همین مرورگر ذخیره می‌شوند.",
        permissions: ["TICKETS_READ"]},
    {id: "reminders", group: "personal", label: "یادآورها", icon: "bell",
        title: "یادآورها", description: "پیگیری‌هایی که باید سر وقت انجام شوند.",
        permissions: ["TICKETS_READ"]},
    {id: "saved", group: "personal", label: "ذخیره‌شده‌ها", icon: "bookmark",
        title: "ذخیره‌شده‌ها", description: "درخواست‌هایی که می‌خواهید دم دست باشند.",
        permissions: ["TICKETS_READ"]},
    {id: "system", group: "admin", label: "وضعیت سیستم", icon: "pulse",
        title: "وضعیت و پایداری سیستم", description: "سلامت سرویس‌ها، اتصال‌ها، نسخه و دسترسی‌های هر نقش.",
        permissions: ["SETTINGS_MANAGE", "USERS_MANAGE", "ROLES_MANAGE"]},
]);

const flagKey = "radpa:flags";

function localFlags(storage = globalThis.localStorage) {
    try {
        return JSON.parse(storage?.getItem(flagKey) || "{}") || {};
    } catch {
        return {};
    }
}

export function featureEnabled(id, serverFlags = {}, storage) {
    const local = localFlags(storage);
    if (Object.hasOwn(local, id)) return local[id] !== false;
    if (serverFlags && Object.hasOwn(serverFlags, id)) return serverFlags[id] !== false;
    return true;
}

export function featureViews(identity, serverFlags, storage) {
    return features
        .filter(feature => featureEnabled(feature.id, serverFlags, storage))
        .filter(feature => feature.permissions.some(permission => hasPermission(identity, permission)))
        .map(feature => feature.id);
}

export function featureById(id) {
    return features.find(feature => feature.id === id);
}

// Adds one nav button per feature to its group; groups without visible items stay hidden.
export function mountFeatureNav(nav, icon, esc) {
    for (const [group, label] of Object.entries(featureGroups)) {
        let box = nav.querySelector('[data-feature-group="' + group + '"]');
        if (!box) {
            box = document.createElement("details");
            box.className = "nav-group";
            box.dataset.featureGroup = group;
            box.dataset.navSection = "";
            box.innerHTML = "<summary>" + esc(label) + '</summary><div class="nav-items"></div>';
            nav.append(box);
        }
        const items = box.querySelector(".nav-items");
        for (const feature of features.filter(item => item.group === group)) {
            if (box.querySelector('[data-nav="' + feature.id + '"]')) continue;
            const button = document.createElement("button");
            button.type = "button";
            button.dataset.nav = feature.id;
            button.innerHTML = '<span aria-hidden="true">' + icon(feature.icon) + "</span><span>" + esc(feature.label) + "</span>";
            items.append(button);
        }
    }
}

export function syncNavGroups(nav) {
    nav.querySelectorAll(".nav-group").forEach(group => {
        group.hidden = !group.querySelector("[data-nav]:not([hidden]), [data-spot-open]:not([hidden])");
    });
}
