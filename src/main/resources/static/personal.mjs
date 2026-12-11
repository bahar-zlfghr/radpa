// "میز کار من": notes, reminders and saved requests.
// Kept in this browser only (per user); nothing is sent to the server or to Jira.
import {calendarMarkup} from "./persian-calendar.mjs";

const keyFor = username => "radpa:personal:" + (username || "guest");
const empty = () => ({notes: [], reminders: [], saved: []});

export function loadPersonal(username, storage = globalThis.localStorage) {
    try {
        const data = JSON.parse(storage?.getItem(keyFor(username)) || "null");
        return {...empty(), ...(data || {})};
    } catch {
        return empty();
    }
}

export function savePersonal(username, data, storage = globalThis.localStorage) {
    try {
        storage?.setItem(keyFor(username), JSON.stringify(data));
        return true;
    } catch {
        return false;
    }
}

const newId = () => Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
const startOfDay = time => { const d = new Date(time); d.setHours(0, 0, 0, 0); return d.getTime(); };

export function reminderSummary(personal, now = Date.now()) {
    const open = personal.reminders.filter(item => !item.done && item.due);
    const tomorrow = startOfDay(now) + 86_400_000;
    return {
        today: open.filter(item => item.due >= now && item.due < tomorrow).length,
        overdue: open.filter(item => item.due < now).length,
    };
}

export function addNote(personal, text, ticketKey = "") {
    const body = String(text || "").trim();
    if (!body) return personal;
    return {...personal, notes: [{id: newId(), text: body, ticketKey, at: Date.now()}, ...personal.notes]};
}

export function addReminder(personal, title, due, ticketKey = "") {
    const text = String(title || "").trim();
    if (!text) return personal;
    return {...personal, reminders: [...personal.reminders,
        {id: newId(), title: text, due: due || null, ticketKey, done: false}].sort((a, b) => (a.due ?? Infinity) - (b.due ?? Infinity))};
}

export function toggleSaved(personal, ticketKey) {
    const saved = personal.saved.includes(ticketKey)
        ? personal.saved.filter(key => key !== ticketKey)
        : [ticketKey, ...personal.saved];
    return {...personal, saved};
}

export function updateItem(personal, list, id, change) {
    return {...personal, [list]: personal[list].map(item => item.id === id ? {...item, ...change} : item)};
}

export function removeItem(personal, list, id) {
    return {...personal, [list]: personal[list].filter(item => (item.id ?? item) !== id)};
}

const timeFormat = new Intl.DateTimeFormat("fa-IR-u-ca-persian", {weekday: "short", day: "numeric", month: "short", hour: "2-digit", minute: "2-digit"});

function emptyState(icon, title, hint) {
    return '<div class="me-empty">' + icon + "<h3>" + title + "</h3><p>" + hint + "</p></div>";
}

const deviceNote = '<p class="me-device">روی همین مرورگر ذخیره می‌شود و برای دیگران دیده نمی‌شود.</p>';

export function notesView(personal, {esc, icon, selection, query = ""}) {
    const note = selection === "" ? null : personal.notes.find(item => item.id === selection) ?? personal.notes[0];
    const visible = personal.notes.filter(item => item.text.toLocaleLowerCase().includes(query.toLocaleLowerCase()));
    const form = '<form class="me-compose" data-personal-form="note"><label class="visually-hidden" for="note-text">یادداشت تازه</label>'
        + '<textarea id="note-text" name="text" rows="7" maxlength="2000" placeholder="یادداشتتان را بنویسید…" required></textarea>'
        + '<div class="me-compose-row"><input name="ticketKey" dir="ltr" maxlength="40" placeholder="کلید درخواست (اختیاری)" aria-label="کلید درخواست">'
        + '<button class="primary" type="submit">افزودن یادداشت</button></div></form>';
    const list = visible.map(item => '<li><button type="button" data-note-open="' + esc(item.id) + '" aria-pressed="' + (item.id === note?.id) + '"><strong>'
        + esc(item.text.split('\n')[0]) + "</strong><time>" + timeFormat.format(new Date(item.at)) + "</time></button></li>").join("");
    const editor = note ? '<article class="note-document"><div class="me-meta"><time>' + timeFormat.format(new Date(note.at)) + '</time>'
        + (note.ticketKey ? '<button type="button" class="me-chip" data-open-key="' + esc(note.ticketKey) + '"><bdi>' + esc(note.ticketKey) + "</bdi></button>" : "")
        + '<button type="button" class="me-remove" data-personal-remove="notes" data-id="' + esc(note.id) + '">حذف یادداشت</button>'
        + '</div><p>' + esc(note.text) + '</p></article>' : form;
    return '<div class="notes-layout"><aside class="notes-list" aria-labelledby="notes-list-title"><header><h2 id="notes-list-title">' + icon("note") + ' یادداشت‌ها</h2>'
        + '<button class="cop-icon" type="button" data-note-new aria-label="یادداشت تازه" title="یادداشت تازه">' + icon("compose") + '</button></header>'
        + '<label class="visually-hidden" for="notes-query">جست‌وجو در یادداشت‌ها</label><input id="notes-query" class="search" type="search" placeholder="جست‌وجو" value="' + esc(query) + '">'
        + (list ? '<ul>' + list + '</ul>' : '<p class="empty">' + (query ? 'یادداشتی پیدا نشد.' : 'هنوز یادداشتی ندارید.') + '</p>')
        + '</aside><section class="notes-editor" aria-label="یادداشت">' + editor + deviceNote + '</section></div>';
}

export function remindersView(personal, {esc, icon, fa = String, now = Date.now(), filter = "all"}) {
    const form = '<form class="me-compose reminder-form" data-personal-form="reminder"><div class="reminder-form-grid">'
        + '<label class="reminder-title">عنوان یادآور<input name="title" maxlength="200" placeholder="چه چیزی را پیگیری کنید؟" required></label>'
        + calendarMarkup()
        + '<label class="reminder-ticket">کلید درخواست<input name="ticketKey" dir="ltr" maxlength="40" placeholder="اختیاری"></label>'
        + '<button class="primary" type="submit">افزودن یادآور</button></div></form>';
    const tomorrow = new Date(startOfDay(now));
    tomorrow.setDate(tomorrow.getDate() + 1);
    const groups = [
        ["today", "امروز", "clock", item => !item.done && item.due >= now && item.due < tomorrow.getTime()],
        ["scheduled", "زمان‌بندی‌شده", "bell", item => !item.done && item.due >= now],
        ["all", "همه", "list", () => true],
        ["overdue", "عقب‌افتاده", "alert", item => !item.done && item.due && item.due < now],
    ].map(([key, title, symbol, matches]) => ({key, title, symbol, items: personal.reminders.filter(matches)}));
    const group = groups.find(item => item.key === filter) ?? groups[2];
    const tiles = '<div class="reminder-tiles" role="group" aria-label="فهرست‌های یادآور">' + groups.map(item =>
        '<button type="button" data-reminder-filter="' + item.key + '" aria-pressed="' + (item === group) + '">' + icon(item.symbol) + '<strong>'
        + fa(item.items.length) + '</strong><span>' + item.title + '</span></button>').join('') + '</div>';
    const rows = group.items.map(item => {
        const late = !item.done && item.due && item.due < now;
        return '<li class="me-item me-reminder' + (item.done ? " done" : "") + (late ? " late" : "") + '">'
            + '<button type="button" class="me-check" data-personal-done="' + esc(item.id) + '" aria-pressed="' + item.done + '" aria-label="انجام شد">' + icon("check") + "</button>"
            + '<div><p>' + esc(item.title) + '</p><div class="me-meta">'
            + (item.due ? "<time>" + (late ? "گذشته · " : "") + timeFormat.format(new Date(item.due)) + "</time>" : "<span>بدون زمان</span>")
            + (item.ticketKey ? '<button type="button" class="me-chip" data-open-key="' + esc(item.ticketKey) + '"><bdi>' + esc(item.ticketKey) + "</bdi></button>" : "")
            + '<button type="button" class="me-remove" data-personal-remove="reminders" data-id="' + esc(item.id) + '" aria-label="حذف یادآور">حذف</button></div></div></li>';
    }).join("");
    return '<section class="me-page reminders-page">' + tiles + '<h2>' + group.title + '</h2>' + (rows ? '<ul class="me-list">' + rows + "</ul>"
        : '<p class="empty">یادآوری در این فهرست نیست.</p>') + form + deviceNote + "</section>";
}

export function savedView(personal, tickets, {esc, icon, badge}) {
    const byKey = new Map(tickets.map(ticket => [ticket.key, ticket]));
    const options = tickets.filter(ticket => !personal.saved.includes(ticket.key)).slice(0, 200)
        .map(ticket => '<option value="' + esc(ticket.key) + '">' + esc(ticket.key + " — " + (ticket.title || "")) + "</option>").join("");
    const form = options ? '<form class="me-compose" data-personal-form="saved"><div class="me-compose-row">'
        + '<select name="ticketKey" aria-label="درخواست برای ذخیره" required><option value="">انتخاب درخواست…</option>' + options + "</select>"
        + '<button class="primary" type="submit">ذخیره</button></div></form>' : "";
    const list = personal.saved.length ? '<ul class="me-list">' + personal.saved.map(key => {
        const ticket = byKey.get(key);
        return '<li class="me-item me-saved"><button type="button" class="me-open" data-open-key="' + esc(key) + '"><strong>'
            + esc(ticket?.title || key) + "</strong><span><bdi>" + esc(key) + "</bdi></span></button>"
            + (ticket ? badge(ticket) : "") + '<button type="button" class="me-remove" data-personal-remove="saved" data-id="' + esc(key) + '" aria-label="برداشتن از ذخیره‌شده‌ها">برداشتن</button></li>';
    }).join("") + "</ul>" : emptyState(icon("bookmark"), "چیزی ذخیره نشده", "درخواستی را که مدام سراغش می‌روید اینجا نگه دارید.");
    return '<section class="me-page saved-page">' + list + (form ? '<details class="saved-add"><summary>افزودن به ذخیره‌شده‌ها</summary>' + form + '</details>' : '') + deviceNote + "</section>";
}
