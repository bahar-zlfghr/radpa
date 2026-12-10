// "میز کار من": notes, reminders and saved requests.
// Kept in this browser only (per user); nothing is sent to the server or to Jira.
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

const timeFormat = new Intl.DateTimeFormat("fa-IR", {weekday: "short", day: "numeric", month: "short", hour: "2-digit", minute: "2-digit"});

function emptyState(icon, title, hint) {
    return '<div class="me-empty">' + icon + "<h3>" + title + "</h3><p>" + hint + "</p></div>";
}

const deviceNote = '<p class="me-device">روی همین مرورگر ذخیره می‌شود و برای دیگران دیده نمی‌شود.</p>';

export function notesView(personal, {esc, icon}) {
    const form = '<form class="me-compose" data-personal-form="note"><label class="visually-hidden" for="note-text">یادداشت تازه</label>'
        + '<textarea id="note-text" name="text" rows="2" maxlength="2000" placeholder="چه چیزی را می‌خواهید یادتان بماند؟" required></textarea>'
        + '<div class="me-compose-row"><input name="ticketKey" dir="ltr" maxlength="40" placeholder="کلید درخواست (اختیاری)" aria-label="کلید درخواست">'
        + '<button class="primary" type="submit">افزودن یادداشت</button></div></form>';
    const list = personal.notes.length ? '<ul class="me-list">' + personal.notes.map(note =>
        '<li class="me-item"><p>' + esc(note.text) + '</p><div class="me-meta">'
        + (note.ticketKey ? '<button type="button" class="me-chip" data-open-key="' + esc(note.ticketKey) + '"><bdi>' + esc(note.ticketKey) + "</bdi></button>" : "")
        + "<time>" + timeFormat.format(new Date(note.at)) + '</time><button type="button" class="me-remove" data-personal-remove="notes" data-id="' + esc(note.id) + '" aria-label="حذف یادداشت">حذف</button></div></li>').join("") + "</ul>"
        : emptyState(icon("note"), "هنوز یادداشتی ندارید", "اولین نکته را بالا بنویسید.");
    return '<section class="me-page">' + form + list + deviceNote + "</section>";
}

export function remindersView(personal, {esc, icon, now = Date.now()}) {
    const form = '<form class="me-compose" data-personal-form="reminder"><div class="me-compose-row">'
        + '<input name="title" maxlength="200" placeholder="چه چیزی را پیگیری کنید؟" aria-label="عنوان یادآور" required>'
        + '<input name="due" type="datetime-local" aria-label="زمان یادآوری">'
        + '<input name="ticketKey" dir="ltr" maxlength="40" placeholder="کلید درخواست" aria-label="کلید درخواست">'
        + '<button class="primary" type="submit">افزودن یادآور</button></div></form>';
    const rows = personal.reminders.map(item => {
        const late = !item.done && item.due && item.due < now;
        return '<li class="me-item me-reminder' + (item.done ? " done" : "") + (late ? " late" : "") + '">'
            + '<button type="button" class="me-check" data-personal-done="' + esc(item.id) + '" aria-pressed="' + item.done + '" aria-label="انجام شد">' + icon("check") + "</button>"
            + '<div><p>' + esc(item.title) + '</p><div class="me-meta">'
            + (item.due ? "<time>" + (late ? "گذشته · " : "") + timeFormat.format(new Date(item.due)) + "</time>" : "<span>بدون زمان</span>")
            + (item.ticketKey ? '<button type="button" class="me-chip" data-open-key="' + esc(item.ticketKey) + '"><bdi>' + esc(item.ticketKey) + "</bdi></button>" : "")
            + '<button type="button" class="me-remove" data-personal-remove="reminders" data-id="' + esc(item.id) + '" aria-label="حذف یادآور">حذف</button></div></div></li>';
    }).join("");
    return '<section class="me-page">' + form + (rows ? '<ul class="me-list">' + rows + "</ul>"
        : emptyState(icon("bell"), "یادآوری تنظیم نشده", "برای پیگیری‌های امروز یک یادآور بسازید.")) + deviceNote + "</section>";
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
    return '<section class="me-page">' + form + list + deviceNote + "</section>";
}
