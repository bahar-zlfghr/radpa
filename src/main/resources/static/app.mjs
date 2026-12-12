import {createJiraListWorkspace} from "./jira-list-workspace.mjs";
import {createKnowledgeWorkspace} from "./knowledge-workspace.mjs";
import {createAccessWorkspace} from "./access-workspace.mjs";
import {createSettingsWorkspace} from "./settings-workspace.mjs";
import {createProcessingHealth} from "./processing-health.mjs";
import {openJiraClosures,checkClosureNotice} from "./jira-closure.mjs";
import {openJiraAssistance} from "./jira-assistance.mjs";
import {fieldLabels, phases} from './labels.mjs';
import {jiraLogView, loadJiraStatus, publishJiraLog, jiraReviewConnectUrl, takeJiraReviewIntent} from "./jira.mjs";
import {deskSelection, emptyCase, filters, queueTitle, renderDesk, renderDeskFilters, renderJiraReview, renderRows, renderTicket, saveTicketButton} from "./desk.mjs";
import {renderJiraDesk} from "./jira-desk.mjs";
import {renderDashboard} from "./dashboard.mjs";
import {jiraOpenLink, ticketIcon} from "./ticket-icons.mjs";
import {allowedViews, canPublishJiraLogs, hasPermission, roleNames} from "./access.mjs";
import {featureById, featureViews, mountFeatureNav, syncNavGroups} from "./features.mjs";
import {addNote, addReminder, loadPersonal, notesView, reminderSummary, remindersView, removeItem, savePersonal, savedView, toggleSaved, updateItem} from "./personal.mjs";
import {loadSystem, systemView} from "./system.mjs";
import {applyTheme, mountMySettings, startGuide} from "./experience.mjs";
import {symbol} from "./symbols.mjs";
import {mountWorkspaceTools} from "./workspace-tools.mjs";
import {handleCalendarClick, reminderTimestamp} from "./persian-calendar.mjs";

const $ = selector => document.querySelector(selector);
const messages = new Map(Array.from($("#workspace-messages").content.querySelectorAll("[data-key]"),
    entry => [entry.dataset.key, entry.textContent]));
const message = key => messages.get(key);
const jiraMessage = key => message("jira-desk." + key);
const reviewMessage = key => message("jira-review." + key);
const emailMessage = key => message("jira-email." + key);
const notificationDuration = 10_000;
const htmlEntities = {
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;'
};
const esc = value => String(value ?? '').replace(/[&<>"']/g, character => htmlEntities[character]);
const fa = value => String(value).replace(/\d/g, digit => '۰۱۲۳۴۵۶۷۸۹'[Number(digit)]);

const iconPaths = {
    inbox: '<rect x="3" y="4" width="18" height="16" rx="3"/><path d="M3 13h5l2 3h4l2-3h5"/>',
    dashboard: '<rect x="3.5" y="3.5" width="7" height="7" rx="1.5"/><rect x="13.5" y="3.5" width="7" height="7" rx="1.5"/><rect x="3.5" y="13.5" width="7" height="7" rx="1.5"/><rect x="13.5" y="13.5" width="7" height="7" rx="1.5"/>',
    link: '<path d="M10 7l2-2a4 4 0 016 6l-2 2m-2 4l-2 2a4 4 0 01-6-6l2-2m1 4l6-6"/>',
    activity: '<path d="M3 12h4l3-6 4 12 3-6h4"/>',
    clock: '<circle cx="12" cy="12" r="8"/><path d="M12 7v5l3 2"/>',
    alert: '<circle cx="12" cy="12" r="8"/><path d="M12 7v6m0 2v2"/>',
    arrow: '<path d="M20 12H5m6-6-6 6 6 6"/>',
    menu: '<path d="M4 6h16M4 12h16M4 18h16"/>',
    sidebar: '<rect x="4" y="4" width="16" height="16" rx="2"/><path d="M14 4v16"/>',
    logout: '<path d="M12 4H5v16h7m0-8h8m-4-4 4 4-4 4"/>',
    book: '<path d="M12 5c-3-2-6-2-9-1v15c3-1 6-1 9 1 3-2 6-2 9-1V4c-3-1-6-1-9 1v15"/>',
    settings: '<path d="M4 7h16M4 17h16"/><circle cx="9" cy="7" r="3" fill="white"/><circle cx="15" cy="17" r="3" fill="white"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    close: '<path d="m6 6 12 12M18 6 6 18"/>',
    compose: '<path d="M12 5H5v14h14v-7m-9 2 1-4 7-7 3 3-7 7z"/>',
    upload: '<path d="M12 16V4m-4 4 4-4 4 4M4 16v4h16v-4"/>',
    check: '<path d="m5 12 4 4L19 6"/>',
    users: '<path d="M16 21v-2a4 4 0 00-4-4H6a4 4 0 00-4 4v2m8-10a4 4 0 100-8 4 4 0 000 8zm10 10v-2a4 4 0 00-3-3.87M16 3.13a4 4 0 010 7.75"/>',
    home: '<path d="M4 11l8-7 8 7v9H4z"/><path d="M10 20v-5h4v5"/>',
    list: '<path d="M8 6h12M8 12h12M8 18h12"/><circle cx="4" cy="6" r="1"/><circle cx="4" cy="12" r="1"/><circle cx="4" cy="18" r="1"/>',
    note: '<path d="M6 3h9l4 4v14H6z"/><path d="M9 11h7M9 15h7M9 7h4"/>',
    bell: '<path d="M6 16V11a6 6 0 0112 0v5l2 2H4z"/><path d="M10 20a2 2 0 004 0"/>',
    bookmark: '<path d="M7 3h10v18l-5-4-5 4z"/>',
    pulse: '<path d="M3 12h4l2-5 4 10 2-5h6"/>',
    spark: '<path d="M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z"/><path d="M19 16l.7 1.8 1.8.7-1.8.7L19 21l-.7-1.8-1.8-.7 1.8-.7z"/>',
    search: '<circle cx="11" cy="11" r="6.5"/><path d="m20 20-4.2-4.2"/>'
};
const navIcon = name => symbol(name) || icon(name);
const icon = name => '<svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" aria-hidden="true">'
    + (iconPaths[name] || '') + '</svg>';
let personal = {notes: [], reminders: [], saved: []}, systemData;
let state, currentUser, serverSkew = 0;
let syncWorkspaceTools = () => {};

async function api(method, path, body) {
    const multipart = body instanceof FormData;
    const response = await fetch('/api' + path, {
        method,
        headers: {'X-Radpa-Client': 'mvp', ...(!multipart && body !== undefined ? {'Content-Type': 'application/json'} : {})},
        body: body === undefined ? undefined : multipart ? body : JSON.stringify(body),
        cache: 'no-store'
    }).catch(() => { throw Error(message("workspace.connectionFailed")); });
    const data = await response.json().catch(() => null);
    if (!response.ok || data === null) {
        if (response.status === 401) location.replace("/login.html" + location.hash);
        if (response.status === 409 && !path.startsWith('/integrations/') && !path.startsWith('/admin/')) {
            await refresh();
            render();
        }
        throw Object.assign(Error(data?.message || message("workspace.connectionFailed")), {status: response.status});
    }
    return data;
}

function accept(data) {
    state = data;
    serverSkew = data.serverTime - Date.now();
}

async function refresh() {
    try {
        accept(await api('GET', '/state'));
    } catch (error) {
        // A role administrator need not be allowed to read ticket data.
        if (error.status !== 403 || !(hasPermission(currentUser, 'USERS_MANAGE') || hasPermission(currentUser, 'ROLES_MANAGE'))) throw error;
        accept({serverTime: Date.now(), offset: 0, tickets: [], knowledge: [], settings: {waitMinutes: 0}, jiraDesk: false});
    }
}

const processingHealth=createProcessingHealth({api,identity:()=>currentUser,onChange:()=>{
    const card=document.querySelector("[data-processing-health]");
    if(view==="dashboard"&&card)card.outerHTML=processingHealth.markup({esc,fa});
}});

let selected, view = "dashboard", filter = "all", query = "";
let detailTab = "overview", mobileDetail = false;
let menuOpen = false;
let focusedCase = false;
let noteSelection, noteQuery = "", reminderFilter = "all";
let sidebarCollapsed = false;
const compactSidebar = matchMedia("(max-width: 820px)");

function syncSidebar() {
    const toggle = $("#menu-toggle");
    const expanded = compactSidebar.matches ? menuOpen : !sidebarCollapsed;
    toggle.setAttribute("aria-expanded", expanded);
    toggle.setAttribute("aria-label", expanded ? "بستن نوار کناری" : "باز کردن نوار کناری");
    $("#app-nav").dataset.open = menuOpen;
    $(".shell").classList.toggle("sidebar-collapsed", sidebarCollapsed);
    $("#workspace-sidebar").inert = !compactSidebar.matches && sidebarCollapsed;
}

compactSidebar.addEventListener("change", syncSidebar);
const now = () => Date.now() + serverSkew + state.offset;
function toast(text, tone = "info") {
    const region = $(tone === "info" ? "#notifications-status" : "#notifications-alert");
    if (Array.from(region.children).some(item => item.textContent === text && item.dataset.tone === tone)) return;
    const item = document.createElement("div");
    item.className = "workspace-notification";
    item.dataset.tone = tone;
    item.textContent = text;
    region.append(item);
    setTimeout(() => item.remove(), notificationDuration);
}

function notifyCustomerMessage(customer) {
    const feedback = {
        REJECTED: ["messageRejected", "error"],
        POSTING: ["messagePosting", "warning"],
        SENT: ["messageSent", "warning"],
        COMPLETE: ["messageComplete", "info"]
    }[customer?.status];
    if (feedback) toast(reviewMessage(feedback[0]), feedback[1]);
}

async function command(t, action, body = {}, {resumeReview = false} = {}) {
    if (pendingTicketCommands.has(t.id)) return;
    pendingTicketCommands.add(t.id);
    try {
        if (view === "inbox" && !$("#modal").open) render();
        if (action === "analyze" && t.jira) {
            const review = await api("GET", "/jira-review/session");
            if (review.configured) {
                if (review.connected) {
                    try {
                        const {state: next, ...result} = await api("POST",
                            "/tickets/" + encodeURIComponent(t.id) + "/jira-review", {version: t.version});
                        accept(next);
                        jiraReviewRuns.set(t.id, result);
                        jiraCustomerMessages.set(t.id, result.customerMessage);
                        const completed = result.published || result.supportLinks;
                        toast(reviewMessage(completed ? "analyzed" : "publishFailed"), completed ? "info" : "warning");
                        if (result.customerMessage?.status !== "COMPLETE") notifyCustomerMessage(result.customerMessage);
                        return "jira-review";
                    } catch (error) {
                        if (error.status !== 428) throw error;
                    }
                }
                if (resumeReview) throw Error(reviewMessage("connectionFailed"));
                location.assign(jiraReviewConnectUrl(t, currentUser.username));
                return "connecting";
            }
            if (resumeReview) throw Error(reviewMessage("unavailable"));
        }
        accept(await api('POST', '/tickets/' + encodeURIComponent(t.id) + '/' + action, {version: t.version, ...body}));
    } finally {
        pendingTicketCommands.delete(t.id);
    }
}

async function analyzeTicket(ticket, resumeReview = false) {
    try {
        const outcome = await command(ticket, "analyze", {}, {resumeReview});
        if (outcome === "connecting") return;
        if (selected === ticket.id) detailTab = "analysis";
        if (outcome !== "jira-review") toast(message("tickets.analyzed"));
        render();
        if (view === "inbox" && selected === ticket.id) {
            const heading = $("#desk-tab-content h3");
            heading?.setAttribute("tabindex", "-1");
            heading?.focus({preventScroll: true});
        }
    } catch (error) {
        if (view === "inbox") render();
        throw error;
    }
}

const ticketDateFormatter = new Intl.DateTimeFormat('fa-IR-u-ca-persian', {
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit'
});
const date = timestamp => ticketDateFormatter.format(new Date(timestamp));
const badge = t => '<span class="badge ' + t.phase + '">' + phases[t.phase] + '</span>';

const pages = {
    dashboard: ["خانه", "آنچه امروز منتظر شماست."],
    inbox: ["درخواست‌ها", "درخواست را از صف انتخاب کنید تا مرحلهٔ فعلی و اقدام بعدی را ببینید."],
    knowledge: ["دانش پشتیبانی", "سوابق و شرایط کاربردشان را پیدا و بازبینی کنید."],
    evaluation: ["ارزیابی ردپا", "پیشنهاد ردپا را با پاسخ مرجع تحلیلگر مقایسه کنید."],
    settings: ["تنظیمات ردپا", "تنظیمات محیط نمونه و مهلت پاسخ را مدیریت کنید."],
    users: ["مدیریت دسترسی", "کاربران، نقش‌ها و مجوزهای هر نقش را مدیریت کنید."],
};

const content = {
    dashboard: () => renderDashboard(deskTickets(), {...deskHelpers, icon: navIcon, identity: currentUser, localMode: currentUser.loginMode !== 'oidc', knowledge: state.knowledge, reminders: reminderSummary(personal, now()), reminderItems: visibleViews().includes("reminders") ? personal.reminders : null, greeting: greeting()}),
    inbox: () => state.jiraDesk ? renderJiraInbox() : renderDesk(deskTickets(), deskState(), deskHelpers),
    knowledge: () => knowledgeView(),
    evaluation: () => evaluationView(),
    settings: () => settingsView(),
    users: () => usersView(),
    notes: () => notesView(personal, {esc, icon, selection: noteSelection, query: noteQuery}),
    reminders: () => remindersView(personal, {esc, icon, fa, now: now(), filter: reminderFilter}),
    saved: () => savedView(personal, deskTickets(), {esc, icon, badge}),
    system: () => systemView(systemData, {esc, fa, icon: navIcon, identity: currentUser, jiraStatus, intakeEnabled: state.jiraDesk}),
};
for (const id of Object.keys(content)) {
    const feature = featureById(id);
    if (feature) pages[id] = [feature.title, feature.description];
}

const dayFormatter = new Intl.DateTimeFormat('fa-IR-u-ca-persian', {weekday: 'long', day: 'numeric', month: 'long'});
function greeting() {
    const hour = new Date(now()).getHours();
    const part = hour < 12 ? 'صبح بخیر' : hour < 17 ? 'ظهر بخیر' : 'عصر بخیر';
    return dayFormatter.format(new Date(now())) + ' | ' + part + (currentUser?.username ? ' ' + currentUser.username : '');
}
function visibleViews() {
    const views = allowedViews(currentUser, currentUser.loginMode);
    if (!views.includes("settings") && hasPermission(currentUser, "JIRA_READ")) views.push("settings");
    return [...views, ...featureViews(currentUser, state?.features)];
}
function storePersonal(next) {
    personal = next;
    const stored = savePersonal(currentUser.username, personal);
    if (!stored) toast('ذخیره روی این مرورگر ممکن نشد.', 'warning');
    render();
    return stored;
}
function openTicketByKey(key) {
    const ticket = deskTickets().find(t => t.key === key);
    const remoteKey = state.jiraDesk && hasPermission(currentUser, "JIRA_READ") && /^[A-Z][A-Z0-9_]*-\d+$/.test(key);
    if (!ticket && !remoteKey) {
        toast('درخواست ' + key + ' در میز فعلی پیدا نشد.', 'warning');
        return;
    }
    filter = 'all';
    query = '';
    return go('inbox', ticket?.key ?? key);
}

function header() {
    const [pageTitle, description] = pages[view];
    const title = view === "inbox" ? queueTitle(filter) : pageTitle;
    const create = hasPermission(currentUser, 'TICKETS_READ') && hasPermission(currentUser, 'TICKETS_WRITE') && !state.jiraDesk && view === "dashboard" ? '<button class="secondary create-ticket" data-action="new">'
        + icon("plus") + 'ثبت درخواست نمونه</button>' : "";
    return '<header class="topbar"><div><h1 tabindex="-1">' + title + '</h1><p>' + description + '</p><small>'
        + esc((currentUser.roles || [currentUser.role]).map(id => access.roles.find(r => r.id === id)?.name || roleNames[id] || id).join('، ')) + ' · ' + esc(currentUser.username || '') + '</small></div>'
        + '<div class="actions">' + create + '<button type="button" class="secondary logout-button" data-action="logout" aria-label="خروج از ردپا">'
        + icon("logout") + '<span>خروج</span></button></div></header>';
}
function exportJson(value, name) {
    const url = URL.createObjectURL(new Blob([JSON.stringify(value, null, 2)], {type: 'application/json'}));
    const a = document.createElement('a');
    a.href = url;
    a.download = name;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 2000);
}

let activeJiraSource;
const jiraStatus = {};
const jiraLogRuns = new Map();
const jiraReviewRuns = new Map();
const jiraFeatureRuns = new Map();
const jiraCustomerMessages = new Map();
let jiraMessageSettings;
const customerMessagePath = id => "/tickets/" + encodeURIComponent(id) + "/jira-review/customer-message";
const pendingTicketCommands = new Set();
const deskHelpers = {esc, fa, date, badge, icon, now, evidenceCards: list=>evidenceCards(list), jiraMessage,
    isSaved: key => visibleViews().includes("saved") ? personal.saved.includes(key) : undefined,
    jiraDetail: id => activeJiraSource?.id === id ? activeJiraSource : null,
    jiraReview: id => jiraReviewRuns.get(id),
    jiraCustomerMessage: id => jiraCustomerMessages.get(id),
    jiraMessageSettings: () => jiraMessageSettings,
    reviewMessage,
    busyTicket: id => pendingTicketCommands.has(id),
    get canWriteTicket() { return hasPermission(currentUser, 'TICKETS_WRITE'); },
    get canReviewJira() { return hasPermission(currentUser, 'TICKETS_WRITE') && hasPermission(currentUser, 'JIRA_READ'); },
    ticketResult: key => state.knowledge.find(record => record.source === key + " · نتیجه ثبت‌شده کارشناس"),
    get jiraLogPanel() {
        return canPublishJiraLogs(currentUser) ? (id, projectType) =>
            jiraLogView(jiraLogRuns.get(id) ?? {}, jiraStatus.data, projectType, esc) : null;
    }};
let queueScroll = 0;

async function updateJiraStatus(verify = false) {
    if (jiraStatus.pending) return;
    jiraStatus.pending = true;
    jiraStatus.error = null;
    if (verify) jiraStatus.verifiedAt = null;
    try {
        jiraStatus.data = await loadJiraStatus(api, verify);
        if (verify && jiraStatus.data.reachable) jiraStatus.verifiedAt = Date.now();
    } catch (error) {
        jiraStatus.error = error.message;
        if (view === "inbox" && jiraOpenKey) toast(error.message, "error");
    } finally {
        jiraStatus.pending = false;
        if (view === "system" || view === "inbox") render();
    }
}

function deskTickets() {
    return state.jiraDesk ? state.tickets.filter(ticket => ticket.jira) : state.tickets;
}

let jiraPage = 0, jiraOpenKey;
let jiraDraft = {}, jiraSearchFields = {};
let jiraFeaturePreview;

function jiraRows(){return jiraList.rows();}

function renderJiraInbox() {
    const queue = renderJiraDesk({...deskState(), draft: jiraDraft,
        options: jiraList.catalog, optionStatus: jiraList.optionStatus
    }, jiraRows(), deskHelpers);
    if (!jiraOpenKey) return `<div class="board desk-board jira-board">
        ${queue}
        <section class="detail desk-detail jira-empty-case" aria-label="${esc(jiraMessage("caseLabel"))}">
            ${emptyCase(icon)}
        </section>
    </div>`;
    const ticket = deskTickets().find(t => t.key === jiraOpenKey);
    const preview = jiraFeaturePreview?.key === jiraOpenKey ? jiraFeaturePreview.issue : null;
    const issue = jiraList.source.issues.find(row => row.key === jiraOpenKey) ?? preview;
    const result = jiraFeatureRuns.get(jiraOpenKey);
    const eligible = result || issue?.closed && issue.type?.toLowerCase() === "feature";
    const running = pendingTicketCommands.has(jiraOpenKey);
    const label = esc(reviewMessage("featureReviewAction"));
    const fallback = `<div class="detail-main">
        <div class="case-toolbar"><bdi class="ticket-key">${esc(jiraOpenKey)}</bdi>${saveTicketButton(jiraOpenKey, deskHelpers)}</div>
        <h2 tabindex="-1" id="active-ticket-title">${esc(issue?.title || jiraOpenKey)}</h2>
        <div class="actions">
            ${issue?.browseUrl ? jiraOpenLink(issue.browseUrl, esc) : ""}
            ${eligible && deskHelpers.canReviewJira ? `<button class="primary case-action-label" type="button"
                data-action="analyze-jira-feature" ${running ? "disabled" : ""}>${ticketIcon("analyze")}<span>${label}</span></button>` : ""}
        </div>
        ${result ? `<section id="desk-tab-content">${renderJiraReview(result, esc, reviewMessage)}</section>` : ""}
        ${!eligible ? `<p>${esc(jiraMessage("noCase"))}</p>` : ""}
    </div>`;
    return `<div class="board desk-board jira-board desk-show-detail">
        ${queue}
        <section class="detail desk-detail" aria-label="${esc(jiraMessage("caseLabel"))}">
            <button type="button" class="secondary jira-back" data-back-to-queue>${esc(jiraMessage("backToList"))}</button>
            <div id="detail">${ticket ? renderTicket(ticket, detailTab, deskHelpers) : fallback}</div>
        </section>
    </div>`;
}

async function loadJiraFeaturePreview(key) {
    if (jiraFeaturePreview?.key === key || jiraList.source.issues.some(row => row.key === key)) return;
    const source = {key};
    jiraFeaturePreview = source;
    try {
        const {summary, browseUrl} = await api("GET", "/integrations/jira/issues/" + encodeURIComponent(key));
        source.issue = {...summary, browseUrl};
        if (view === "inbox" && jiraOpenKey === key && jiraFeaturePreview === source) render();
    } catch (error) {
        if (view === "inbox" && jiraOpenKey === key) toast(error.message, "error");
        if (jiraFeaturePreview === source) jiraFeaturePreview = undefined;
    }
}

async function analyzeJiraFeature(key, resume = false) {
    if (!key || pendingTicketCommands.has(key)) return;
    pendingTicketCommands.add(key);
    try {
        render();
        const session = await api("GET", "/jira-review/session");
        if (!session.configured) throw Error(reviewMessage("unavailable"));
        if (session.connected) {
            try {
                const result = await api("POST", "/jira-review/features/" + encodeURIComponent(key));
                jiraFeatureRuns.set(key, result);
                toast(reviewMessage("analyzed"));
                return;
            } catch (error) {
                if (error.status !== 428) throw error;
            }
        }
        if (resume) throw Error(reviewMessage("connectionFailed"));
        location.assign(jiraReviewConnectUrl({key}, currentUser.username));
    } finally {
        pendingTicketCommands.delete(key);
        if (view === "inbox" && jiraOpenKey === key) render();
    }
}

async function loadDeskJira(force = false) {
    const ticket = deskTickets().find(t => t.id === selected);
    if (view !== "inbox" || !ticket?.jira || !hasPermission(currentUser, 'JIRA_READ')
        || state.jiraDesk && ticket.key !== jiraOpenKey) {
        activeJiraSource = null;
        return;
    }
    if (!force && activeJiraSource?.id === ticket.id && activeJiraSource.version === ticket.version) return;
    const source = {id: ticket.id, version: ticket.version};
    activeJiraSource = source;
    try {
        source.data = await api("GET", "/tickets/" + encodeURIComponent(ticket.id) + "/jira");
    } catch (error) {
        source.error = true;
        if (view === "inbox" && activeJiraSource === source && selected === ticket.id) toast(error.message, "error");
    }
    if (view !== "inbox" || activeJiraSource !== source || selected !== ticket.id) return;
    renderOpenTicket();
}

function deskState() {
    return {selected, filter, query, detailTab, mobileDetail};
}

function openTicketTab(ticket) {
    return ticket?.phase === "resolved" ? "result" : "overview";
}

function ensureSelection(preserve = true) {
    const {visible, ticket} = deskSelection(deskTickets(), deskState(), preserve);
    if (!selected) return visible;
    if (ticket?.id !== selected) {
        selected = ticket?.id;
        detailTab = openTicketTab(ticket);
        mobileDetail = false;
    }
    return visible;
}

function renderOpenTicket() {
    const detail = $("#detail");
    if (!detail) return;
    const {visible, ticket} = deskSelection(deskTickets(), deskState());
    const open = state.jiraDesk ? deskTickets().find(row => row.key === jiraOpenKey) : selected ? ticket : null;
    const focus = document.activeElement;
    const attribute = detail.contains(focus) && ["data-tab", "data-action"].find(name => focus.hasAttribute(name));
    const heading = detail.contains(focus) && focus.id;
    detail.innerHTML = renderTicket(open, detailTab,
        {...deskHelpers, outsideFilter: !state.jiraDesk && ticket && !visible.includes(ticket)});
    syncCaseFocus();
    if (heading) document.getElementById(heading)?.focus({preventScroll: true});
    if (attribute) detail.querySelector("[" + attribute + '="' + CSS.escape(focus.getAttribute(attribute)) + '"]')
        ?.focus({preventScroll: true});
}

function syncCaseFocus() {
    const button = $("[data-case-focus]");
    if (!button) focusedCase = false;
    $(".shell").classList.toggle("case-focused", focusedCase);
    button?.setAttribute("aria-pressed", focusedCase);
    button?.setAttribute("title", focusedCase ? "خروج از حالت تمرکز" : "حالت تمرکز");
}

function render() {
    const y = window.scrollY;
    const queue = state.jiraDesk ? $(".jira-board .desk-queue") : $("#rows");
    if (queue?.clientHeight) queueScroll = queue.scrollTop;
    const focused = document.activeElement;
    const attribute = ["data-save-ticket", "data-ticket", "data-jira-open", "data-filter", "data-queue", "data-nav", "data-tab", "data-action"]
        .find(name => focused?.hasAttribute(name));
    if (view === "inbox") {
        if (!state.jiraDesk) ensureSelection();
        else selected = deskTickets().find(ticket => ticket.key === jiraOpenKey)?.id;
    }
    syncSidebar();
    const views = visibleViews();
    const nav = $("#app-nav");
    const previousLink = nav.querySelector('[aria-current="page"]');
    let activeLink;
    nav.querySelectorAll("[data-nav]").forEach(button => {
        button.hidden = !views.includes(button.dataset.nav);
        const active = button.dataset.nav === view && (!button.dataset.navFilter || button.dataset.navFilter === filter);
        button.classList.toggle("active", active);
        if (active) {
            button.setAttribute("aria-current", "page");
            activeLink = button;
        }
        else button.removeAttribute("aria-current");
    });
    syncNavGroups(nav);
    if (activeLink && activeLink !== previousLink) {
        const section = activeLink.closest("[data-nav-section]");
        if (section) section.open = true;
    }
    $("#workspace-main").dataset.view = view;
    $(".workspace-inner").innerHTML = header() + content[view]() + (view==="dashboard"?processingHealth.markup({esc,fa}):"");
    const renderedQueue = state.jiraDesk ? $(".jira-board .desk-queue") : $("#rows");
    if (renderedQueue) renderedQueue.scrollTop = queueScroll;
    syncCaseFocus();
    syncWorkspaceTools();
    if(view==="dashboard")void processingHealth.refresh();
    if (attribute && !$("#modal").open) {
        $("#app").querySelector("[" + attribute + '="' + CSS.escape(focused.getAttribute(attribute)) + '"]')
            ?.focus({preventScroll: true});
    }
    window.scrollTo(0, y);
    void loadDeskJira();
}

function refreshSearchResults(preserve = false) {
    const visible = ensureSelection(preserve);
    const rows = $("#rows");
    const scroll = preserve ? rows.scrollTop : 0;
    rows.innerHTML = renderRows(visible, deskState(), deskHelpers);
    rows.scrollTop = scroll;
    $("#desk-filters").innerHTML = renderDeskFilters(deskTickets(), filter, fa);
    $("#visible-count").textContent = fa(visible.length) + " تیکت";
    renderOpenTicket();
    void loadDeskJira();
}

function applyFilters() {
    history.replaceState(null, "", inboxHash());
    if (state.jiraDesk) {
        jiraOpenKey = undefined;
        jiraPage = 0;
        render();
        void loadJiraList();
        return;
    }
    mobileDetail = false;
    selected = undefined;
    ensureSelection(false);
    render();
    if ($("#rows")) $("#rows").scrollTop = 0;
}

function inboxHash(key = "") {
    return "#inbox" + (key ? "/" + key : "") + (filter === "all" ? "" : "?queue=" + filter);
}

function openQueue(queue) {
    filter = queue;
    query = "";
    queueScroll = 0;
    if (state.jiraDesk) {
        jiraSearchFields = {};
        jiraDraft = {filter};
        jiraPage = 0;
    }
    return go("inbox");
}

async function applyRoute() {
    const [path, params] = location.hash.slice(1).split("?", 2);
    let [requested, key] = path.split("/");
    const views = visibleViews();
    if (requested === "jira") requested = views.includes("settings") ? "settings" : "inbox";
    view = Object.hasOwn(pages, requested) && views.includes(requested) ? requested : "dashboard";
    const previousQueue = filter;
    if (view === "inbox") {
        const queue = new URLSearchParams(params).get("queue");
        filter = filters.some(([id]) => id === queue) ? queue : "all";
        if (previousQueue !== filter) {
            jiraPage = 0;
            queueScroll = 0;
        }
        jiraDraft.filter = filter;
        if (state.jiraDesk) jiraOpenKey = key;
        const ticket = deskTickets().find(t => t.key === key);
        mobileDetail = Boolean(ticket);
        if (ticket) {
            if (selected !== ticket.id) detailTab = openTicketTab(ticket);
            selected = ticket.id;
        } else if (!state.jiraDesk) selected = undefined;
    }
    const canonical = view === "inbox" ? inboxHash(key) : "#" + view;
    if (location.hash !== canonical) history.replaceState(null, "", canonical);
    document.title = (view === "inbox" ? queueTitle(filter) : pages[view][0]) + " | ردپا";
    render();
    if (view === "inbox" && state.jiraDesk) {
        if (!jiraOpenKey || !jiraList.revision || previousQueue !== filter) void loadJiraList();
        void loadJiraOptions();
        if (jiraOpenKey && !selected && deskHelpers.canReviewJira) void loadJiraFeaturePreview(jiraOpenKey);
    }
    if (view === "inbox" && canPublishJiraLogs(currentUser) && !jiraStatus.data) {
        await updateJiraStatus();
    } else if (view === "evaluation") {
        try {
            await knowledge.loadEvaluations();
            if (view === "evaluation") render();
        } catch (error) {
            toast(error.message, "error");
        }
    } else if (view === "system") {
        try {
            systemData = await loadSystem(api, currentUser);
            if (view === "system") render();
        } catch (error) {
            toast(error.message, "error");
        }
    } else if (view === "users") {
        try {
            await loadAccessAdmin();
            if (view === "users") render();
        } catch (error) {
            toast(error.message, "error");
        }
    }
}

async function go(next, key = "") {
    const hash = next === "inbox" ? inboxHash(key) : "#" + next;
    if (location.hash !== hash) history.pushState(null, "", hash);
    await applyRoute();
}
function modal(title, content, onSubmit) {
    const d = $('#modal');
    d.innerHTML = '<form id="modal-form"><div class="modal-head"><h2>' + title + '</h2><button class="close" type="button" data-close aria-label="بستن">×</button></div><div class="modal-body">' + content + '<div class="form-error" role="alert"></div><div class="modal-footer"><button type="button" class="secondary" data-close>انصراف</button><button class="primary" type="submit">ثبت</button></div></div></form>';
    d.querySelectorAll('[data-close]').forEach(b => b.onclick = () => d.close());
    $('#modal-form').addEventListener('invalid', event => {
        const group = event.target.closest('.jira-editor-group');
        if (group) group.open = true;
    }, true);
    let submitting = false;
    $('#modal-form').onsubmit = async e => {
        e.preventDefault();
        if (submitting) return;
        submitting = true;
        const submit = e.target.querySelector('[type=submit]');
        submit.disabled = true;
        try {
            await onSubmit(new FormData(e.target));
            d.close();
            render();
        } catch (err) {
            d.querySelector('.form-error').textContent = err.message;
        } finally {
            submitting = false;
            submit.disabled = false;
        }
    };
    d.showModal();
}

const field = (name, label, type = 'text', value = '') => '<div class="field"><label for="f-' + name + '">' + label + '</label><input id="f-' + name + '" name="' + name + '" type="' + type + '" value="' + esc(value) + '"' + (['title'].includes(name) ? ' required maxlength="180"' : '') + '></div>';

const jiraList=createJiraListWorkspace({api,read:()=>({page:jiraPage,openKey:jiraOpenKey,draft:jiraDraft,filter,fields:jiraSearchFields}),deskTickets,helpers:deskHelpers,esc,jiraMessage,toast,$});
const {load:loadJiraList,loadOptions:loadJiraOptions}=jiraList;
const knowledge=createKnowledgeWorkspace({getState:()=>state,identity:()=>currentUser,api,refresh,modal,field,toast,message,esc,fa,date,setView:next=>{view=next;},render,exportJson,$});
const {evidenceCards,knowledgeView,evaluationView}=knowledge;
const access=createAccessWorkspace({identity:()=>currentUser,api,esc,fa,navIcon,render,toast,message,$,document,isCompact:()=>compactSidebar.matches});
const {usersView,loadAccessAdmin}=access;
const {settingsView,openJiraEmailSettings}=createSettingsWorkspace({getState:()=>state,identity:()=>currentUser,api,modal,toast,esc,navIcon,icon,emailMessage,jiraMessage,document});

function newModal() {
    modal('ثبت تیکت نمونه', field('title', 'عنوان درخواست') + '<div class="field"><label for="f-description">شرح مسئله</label><textarea id="f-description" name="description" required maxlength="6000"></textarea></div><div class="field"><label for="f-module">حوزه درخواست</label><select id="f-module" name="module"><option>نامشخص</option><option>صدور</option><option>مالی</option></select></div><label class="check"><input type="checkbox" name="urgent">رسیدگی فوری است</label>', async fd => {
        const result = await api('POST', '/tickets', {
            title: fd.get('title'),
            description: fd.get('description'),
            module: fd.get('module'),
            urgent: fd.has('urgent')
        });
        accept(result.state);
        filter = "all";
        query = "";
        detailTab = "overview";
        await go("inbox", state.tickets.find(t => t.id === result.id)?.key);
        toast(message("tickets.created"));
    });
}

function replyModal(t) {
    const keys = t.missing.length ? t.missing : Object.keys(fieldLabels);
    modal('پاسخ درخواست‌کننده', '<p class="small">اطلاعات را با برچسب مشخص وارد کنید؛ مقدار از متن آزاد حدس زده نمی‌شود.</p><div class="form-grid">' + keys.map(k => field(k, fieldLabels[k])).join('') + '</div><div class="field"><label for="f-message">توضیح تکمیلی</label><textarea id="f-message" name="message" maxlength="6000"></textarea></div>', async fd => {
        await command(t, 'reply', {
            text: String(fd.get('message') || ''),
            fields: Object.fromEntries(keys.map(k => [k, String(fd.get(k) || '').trim()]))
        });
        detailTab = 'comments';
        toast(message("tickets.replySaved"));
    });
}

function resolveModal(t) {
    modal('ثبت نتیجه رسیدگی', '<div class="field"><label for="f-cause">علت مشخص‌شده توسط کارشناس</label><textarea id="f-cause" name="cause" required maxlength="4000"></textarea></div><div class="field"><label for="f-solution">اقدام انجام‌شده و نتیجه</label><textarea id="f-solution" name="solution" required maxlength="6000"></textarea></div><p class="small">کدام اطلاعات در این رسیدگی لازم بود؟</p>' + Object.entries(fieldLabels).map(([k, l]) => '<label class="check"><input name="requirements" type="checkbox" value="' + k + '">' + l + '</label>').join('') + '<label class="check"><input name="technical" type="checkbox">این مورد نیازمند بررسی پشتیبانی فنی بود</label>', async fd => {
        await command(t, 'resolve', {
            cause: fd.get('cause'),
            solution: fd.get('solution'),
            requirements: fd.getAll('requirements'),
            route: fd.has('technical') ? 'technical' : 'support'
        });
        if (selected === t.id) detailTab = 'result';
        toast(message("tickets.resultSaved"));
    });
}

document.addEventListener('click', async e => {
    try {
        if (e.target.closest("[data-persian-calendar]")) return handleCalendarClick(e.target);
        const bookmark = e.target.closest("[data-save-ticket]");
        if (bookmark && visibleViews().includes("saved")) {
            const key = bookmark.dataset.saveTicket;
            const saved = personal.saved.includes(key);
            if (storePersonal(toggleSaved(personal, key))) {
                toast(saved ? "تیکت از ذخیره‌شده‌ها برداشته شد." : "تیکت در ذخیره‌شده‌ها قرار گرفت.");
            }
            return;
        }
        if (e.target.closest("[data-case-focus]")) {
            focusedCase = !focusedCase;
            syncCaseFocus();
            return;
        }
        if (e.target.closest("#menu-toggle")) {
            if (compactSidebar.matches) menuOpen = !menuOpen;
            else sidebarCollapsed = !sidebarCollapsed;
            syncSidebar();
            return;
        }
        const openKey = e.target.closest("[data-open-key]");
        if (openKey) return await openTicketByKey(openKey.dataset.openKey);
        const remove = e.target.closest("[data-personal-remove]");
        if (remove) return storePersonal(removeItem(personal, remove.dataset.personalRemove, remove.dataset.id));
        const note = e.target.closest("[data-note-open], [data-note-new]");
        if (note) {
            noteSelection = note.dataset.noteOpen || "";
            render();
            if (noteSelection) $('[data-note-open="' + CSS.escape(noteSelection) + '"]')?.focus();
            else $("#note-text")?.focus();
            return;
        }
        const reminderGroup = e.target.closest("[data-reminder-filter]");
        if (reminderGroup) {
            reminderFilter = reminderGroup.dataset.reminderFilter;
            render();
            $('[data-reminder-filter="' + reminderFilter + '"]')?.focus();
            return;
        }
        const done = e.target.closest("[data-personal-done]");
        if (done) {
            const item = personal.reminders.find(reminder => reminder.id === done.dataset.personalDone);
            return storePersonal(updateItem(personal, "reminders", item.id, {done: !item.done}));
        }
        if (e.target.closest("[data-system-refresh]")) {
            systemData = undefined;
            render();
            systemData = await loadSystem(api, currentUser);
            if (view === "system") render();
            return;
        }
        const nav = e.target.closest("[data-nav]");
        if (nav) {
            menuOpen = false;
            if (nav.dataset.navFilter) await openQueue(nav.dataset.navFilter);
            else await go(nav.dataset.nav);
            window.scrollTo(0, 0);
            $(".topbar h1")?.focus({preventScroll: true});
            return;
        }
        if (e.target.closest("[data-desk-reset]")) {
            filter = "all";
            query = "";
            return applyFilters();
        }
        if (e.target.closest("[data-back-to-queue]")) {
            focusedCase = false;
            const previousKey = jiraOpenKey;
            await go("inbox");
            const previousRow = previousKey && $('[data-jira-open="' + CSS.escape(previousKey) + '"]');
            (previousRow || $("#rows .selected") || $("#queue-title"))?.focus();
            return;
        }
        const queue = e.target.closest("[data-queue]");
        if (queue) {
            await openQueue(queue.dataset.queue);
            $("#queue-title")?.focus();
            return;
        }
        if (await knowledge.handleClick(e)) return;
        if (await access.handleClick(e)) return;
        const row = e.target.closest("[data-ticket]");
        if (row) {
            const ticket = state.tickets.find(t => t.id === row.dataset.ticket);
            if (!ticket) return;
            await go("inbox", ticket.key);
            const heading = $("#active-ticket-title");
            heading?.focus({preventScroll: true});
            if (matchMedia("(max-width: 820px)").matches) $("#detail")?.scrollIntoView({block: "start"});
            return;
        }
        const jiraOpen = e.target.closest("[data-jira-open]");
        if (jiraOpen) {
            await go("inbox", jiraOpen.dataset.jiraOpen);
            $("#active-ticket-title")?.focus({preventScroll: true});
            return;
        }
        const jiraPageButton = e.target.closest("[data-jira-page]");
        if (jiraPageButton) {
            const direction = jiraPageButton.dataset.jiraPage;
            jiraPage += Number(direction);
            await loadJiraList();
            $("#queue-title")?.scrollIntoView({block: "nearest"});
            ($('[data-jira-page="' + direction + '"]:not(:disabled)') || $("[data-jira-page-current]"))?.focus({preventScroll: true});
            return;
        }
        if (e.target.closest("[data-jira-refresh]")) {
            jiraPage = 0;
            void loadJiraOptions(true);
            await loadJiraList(true);
            return;
        }
        if (e.target.closest("[data-jira-list-retry]")) {
            await loadJiraList();
            return;
        }
        if (e.target.closest("[data-jira-desk-retry]")) {
            await loadDeskJira(true);
            return;
        }
        const option = e.target.closest("[data-filter]");
        if (option) {
            filter = option.dataset.filter;
            return applyFilters();
        }
        const tab = e.target.closest("[data-tab]");
        if (tab) {
            detailTab = tab.dataset.tab;
            renderOpenTicket();
            $('#detail .case-tabs [aria-pressed="true"]')?.focus({preventScroll: true});
            const ticket = state.tickets.find(row => row.id === selected);
            const projectType = activeJiraSource?.id === ticket?.id && activeJiraSource?.data?.projectType;
            if (detailTab === "analysis" && ticket?.jira && deskHelpers.canReviewJira
                && (!projectType || projectType === "service_desk")
                && !jiraCustomerMessages.has(ticket.id)) {
                const session = await api("GET", "/jira-review/session");
                if (session.configured && session.connected) {
                    const {message: customer} = await api("GET", customerMessagePath(ticket.id)).catch(error => {
                        if (error.status === 404) return {message: null};
                        throw error;
                    });
                    if (!jiraCustomerMessages.has(ticket.id)) {
                        jiraCustomerMessages.set(ticket.id, customer);
                        if (selected === ticket.id && detailTab === "analysis") renderOpenTicket();
                    }
                }
            }
            return;
        }
        const button = e.target.closest('[data-action]'), action = button?.dataset.action;
        if (!action) return;
        if (action === "analyze-jira-feature") {
            await analyzeJiraFeature(jiraOpenKey);
            return;
        }
        if (action === "jira-closures") {
            await openJiraClosures({api,esc,modal,toast,username:currentUser.username,canReviewKnowledge:hasPermission(currentUser,"KNOWLEDGE_REVIEW")});
            return;
        }
        if (action === "jira-assistance") {
            await openJiraAssistance({api,esc,modal,toast,canReviewKnowledge:hasPermission(currentUser,"KNOWLEDGE_REVIEW"),issueKey:jiraOpenKey ?? ""});
            return;
        }
        if (action === "jira-email-settings") {
            button.disabled = true;
            try {
                await openJiraEmailSettings();
            } finally {
                button.disabled = false;
            }
            return;
        }
        if (action === 'logout') {
            await api('POST', '/session/logout');
            location.replace('/login.html');
            return;
        }
        const t = state.tickets.find(t => t.id === selected);
        if (action === "load-jira-message-settings") {
            button.disabled = true;
            try {
                jiraMessageSettings = await api("GET", "/jira-review/message-settings");
                if (view === "inbox" && detailTab === "analysis") renderOpenTicket();
            } finally {
                button.disabled = false;
            }
            return;
        }
        if (action === 'jira-status-check') {
            if (view === "system" && hasPermission(currentUser, "JIRA_READ")) {
                const pending = updateJiraStatus(true);
                render();
                await pending;
            }
            return;
        }
        if (action === 'jira-log-publish') {
            if (!t?.jira || !canPublishJiraLogs(currentUser) || jiraLogRuns.get(t.id)?.pending) return;
            const run = {pending: true};
            jiraLogRuns.set(t.id, run);
            render();
            try {
                run.result = await publishJiraLog(t.id, api);
            } catch (error) {
                if (view === "inbox" && selected === t.id) toast(error.message, "error");
            } finally {
                run.pending = false;
                if (view === "inbox" && selected === t.id) render();
            }
            return;
        }
        if (action === 'new') return newModal();
        if (action === 'reply') return replyModal(t);
        if (action === 'resolve') return resolveModal(t);
        if (action === 'reset') {
            modal('بازنشانی محیط نمونه', '<p>تمام تیکت‌ها و دانش محلی در دیتابیس همین سرور با نمونه اولیه جایگزین می‌شوند. ابتدا در صورت نیاز پشتیبان JSON بگیرید.</p>', async () => {
                accept(await api('POST', '/demo/reset'));
                selected = state.tickets[0]?.id;
                filter = "all";
                query = "";
                detailTab = "overview";
                await go("inbox");
                toast(message("workspace.demoReset"));
            });
            return;
        }
        if (action === 'export') {
            const tickets = state.tickets.map(({jiraTitle, ...ticket}) => ticket);
            const blob = new Blob([JSON.stringify({...state, tickets}, null, 2)], {type: 'application/json'}),
                url = URL.createObjectURL(blob), a = document.createElement('a');
            a.href = url;
            a.download = 'radpa-server-backup.json';
            a.click();
            setTimeout(() => URL.revokeObjectURL(url), 2000);
            return;
        }
        const ticketAction = ["analyze", "start", "handover"].includes(action);
        if (ticketAction && (!t || pendingTicketCommands.has(t.id))) return;
        if (action === "analyze") {
            await analyzeTicket(t);
            return;
        }
        button.disabled = true;
        try {
            if (action === 'start') {
                await command(t, 'start');
                if (selected === t.id) detailTab = "analysis";
                toast(message("tickets.assigned"));
            }
            if (action === 'handover') {
                await command(t, 'handover');
                toast(message("tickets.handedOff"));
            }
            if (action === 'advance') {
                accept(await api('POST', '/demo/advance'));
                toast(message("workspace.demoAdvanced"));
            }
            render();
            if (ticketAction && view === "inbox" && selected === t.id) {
                const heading = detailTab === "analysis" ? $("#desk-tab-content h3") : $("#next-step-title");
                heading?.setAttribute("tabindex", "-1");
                heading?.focus({preventScroll: true});
            }
        } catch (error) {
            if (ticketAction && view === "inbox") render();
            throw error;
        } finally {
            button.disabled = false;
        }
    } catch (err) {
        toast(err.message, "error");
    }
});
function loadOptionsOnInteraction(e) {
    if (e.target.matches("[data-jira-options]")) loadJiraOptions();
}
document.addEventListener('focusin', loadOptionsOnInteraction);
document.addEventListener('pointerdown', loadOptionsOnInteraction);
document.addEventListener('keydown', e => {
    if (e.key === " " || e.key === "Enter" || e.key === "ArrowDown" || e.key === "ArrowUp") loadOptionsOnInteraction(e);
});
document.addEventListener('input', e => {
    const customerForm = e.target.closest(".jira-customer-message-form[data-token]");
    if (customerForm && e.target.name === "body") {
        const customer = jiraCustomerMessages.get(customerForm.dataset.ticketId);
        if (customer?.token === customerForm.dataset.token) customer.body = e.target.value;
        return;
    }
    if (e.target.form?.id === 'jira-search-form') {
        jiraDraft[e.target.name] = e.target.value;
        return;
    }
    knowledge.handleInput(e);
    if (e.target.id === "notes-query") {
        noteQuery = e.target.value;
        render();
        const search = $("#notes-query");
        search.focus({preventScroll: true});
        search.setSelectionRange(e.target.selectionStart, e.target.selectionEnd);
    }
    access.handleInput(e);
    if (e.target.id === 'search') {
        query = e.target.value;
        if (location.hash.startsWith("#inbox/")) history.replaceState(null, "", inboxHash());
        refreshSearchResults();
    }
});
document.addEventListener('submit', async e => {
    if (e.target.matches("[data-home-search]")) {
        e.preventDefault();
        const text = new FormData(e.target).get("q")?.toString().trim() || "";
        const note = text && personal.notes.find(item => item.text.includes(text));
        if (note && !deskTickets().some(ticket => (ticket.key + " " + (ticket.title || "")).includes(text))) return go("notes");
        filter = "all";
        query = text;
        if (state.jiraDesk) {
            jiraSearchFields = text ? {ticket: text} : {};
            jiraDraft = {...jiraSearchFields, filter};
            jiraPage = 0;
        }
        ensureSelection(false);
        await go("inbox");
        return;
    }
    if (e.target.matches("[data-personal-form]")) {
        e.preventDefault();
        const form = new FormData(e.target);
        const kind = e.target.dataset.personalForm;
        const key = form.get("ticketKey")?.toString().trim() || "";
        if (kind === "note") {
            const next = addNote(personal, form.get("text"), key);
            noteSelection = next.notes[0]?.id;
            noteQuery = "";
            storePersonal(next);
            if (noteSelection) $('[data-note-open="' + CSS.escape(noteSelection) + '"]')?.focus();
        }
        if (kind === "reminder") {
            const day = form.get("dueDay");
            const due = reminderTimestamp(day, form.get("dueTime") || "09:00");
            if (day && due === null) return toast("تاریخ یا ساعت یادآور معتبر نیست.", "error");
            storePersonal(addReminder(personal, form.get("title"), due, key));
        }
        if (kind === "saved" && key) storePersonal(toggleSaved(personal, key));
        $("[data-personal-form] textarea, [data-personal-form] input[name=title]")?.focus();
        return;
    }
    if (e.target.matches(".jira-customer-message-form, #jira-message-settings-form")) {
        e.preventDefault();
        const element = e.target;
        const submit = element.querySelector("[type=submit]");
        if (submit.disabled) return;
        submit.disabled = true;
        const form = new FormData(element);
        try {
            if (element.id === "jira-message-settings-form") {
                const settings = Object.fromEntries(["acknowledgement", "clarification"].map(kind => [kind, {
                    mode: form.get(kind + "Mode"), template: form.get(kind + "Template")
                }]));
                jiraMessageSettings = await api("PUT", "/jira-review/message-settings", settings);
                toast(reviewMessage("messageSettingsSaved"));
            } else {
                const {ticketId, token} = element.dataset;
                const reconciliation = element.hasAttribute("data-reconcile");
                const {message: customer} = await api("POST", customerMessagePath(ticketId) + (reconciliation ? "/reconcile" : ""),
                    reconciliation ? {commentId: form.get("commentId"), abandon: false} : {
                        token, body: form.get("body"), retryTransition: element.hasAttribute("data-retry-transition")
                    });
                if (customer?.token) customer.body = form.get("body");
                jiraCustomerMessages.set(ticketId, customer);
                notifyCustomerMessage(customer);
            }
            if (element.isConnected) renderOpenTicket();
        } catch (error) {
            toast(error.message, "error");
        } finally {
            submit.disabled = false;
        }
        return;
    }
    if (await access.handleSubmit(e)) return;
    if (e.target.id === 'jira-search-form') {
        e.preventDefault();
        const {filter: queue, ...fields} = Object.fromEntries(new FormData(e.target));
        filter = queue;
        jiraDraft = {...fields, filter};
        jiraSearchFields = fields;
        jiraPage = 0;
        history.replaceState(null, "", inboxHash(jiraOpenKey));
        render();
        try { await api("PUT","/jira-desk/preferences",jiraDraft); }
        catch (error) { toast(error.message,"warning"); }
        await loadJiraList();
        return;
    }
    if (e.target.id !== 'settings-form') return;
    e.preventDefault();
    try {
        accept(await api('PUT', '/settings', {waitMinutes: Number(new FormData(e.target).get('waitMinutes'))}));
        toast(message("settings.waitSaved"));
    } catch (err) {
        toast(err.message, "error");
    }
});
document.addEventListener('change', e => {
    if (e.target.name === 'requirements') {
        const related = document.querySelector('[data-evidence-field="' + e.target.value + '"]');
        if (related) {
            related.hidden = !e.target.checked;
            related.querySelector('textarea').required = e.target.checked;
        }
    }
});
let refreshing = false;
async function pollState() {
    const editingOtherField = ["INPUT", "TEXTAREA", "SELECT"].includes(document.activeElement.tagName)
        && document.activeElement.id !== "search";
    if (refreshing || pendingTicketCommands.size || $("#modal").open || editingOtherField) return;
    refreshing = true;
    try {
        const session = await api("GET", "/session/status");
        if (!session.signedIn) {
            location.replace("/login.html" + location.hash);
            return;
        }
        if (session.role !== currentUser.role || session.username !== currentUser.username
            || JSON.stringify(session.roles) !== JSON.stringify(currentUser.roles)
            || JSON.stringify(session.permissions) !== JSON.stringify(currentUser.permissions)) {
            jiraReviewRuns.clear();
            jiraFeatureRuns.clear();
            jiraFeaturePreview = undefined;
            jiraCustomerMessages.clear();
            jiraMessageSettings = undefined;
            currentUser = session;
            await applyRoute();
        }
        if(view==="dashboard")void processingHealth.refresh();
        if (!hasPermission(currentUser, 'TICKETS_READ')) return;
        const before = state;
        if (hasPermission(currentUser,"JIRA_READ") && hasPermission(currentUser,"TICKETS_WRITE"))
            void checkClosureNotice({api,esc,modal,toast,username:currentUser.username,canReviewKnowledge:hasPermission(currentUser,"KNOWLEDGE_REVIEW")}).catch(error=>toast(error.message,"warning"));
        const next = await api("GET", "/state");
        if (state !== before || pendingTicketCommands.size) return;
        if (JSON.stringify([next.tickets, next.knowledge, next.settings, next.offset])
            !== JSON.stringify([state.tickets, state.knowledge, state.settings, state.offset])) {
            const newJiraCase = next.tickets.some(ticket => ticket.jira
                && !before.tickets.some(previous => previous.id === ticket.id));
            accept(next);
            if (view === "inbox" && state.jiraDesk && !jiraOpenKey) void loadJiraList(newJiraCase);
            else if (view === "inbox" && !state.jiraDesk && document.activeElement.id === "search") refreshSearchResults(true);
            else if (view !== "users") render();
        }
    } catch {} finally {
        refreshing = false;
    }
}

async function initialize() {
    try {
        currentUser = await api('GET', '/session/status');
        if (!currentUser.signedIn) {
            location.replace("/login.html" + location.hash);
            return;
        }
        await refresh();
        if (hasPermission(currentUser,"JIRA_READ")) {
            const saved=await api("GET","/jira-desk/preferences").catch(() => ({}));
            const {filter: savedFilter="all",...fields}=saved;
            jiraDraft=saved; jiraSearchFields=fields; filter=savedFilter;
        }
    } catch (error) {
        if (error.status !== 401) {
            $('#app').innerHTML = '<main class="panel"><h1>' + esc(message("workspace.startupFailed")) + '</h1><button id="retry" class="primary">' + esc(message("workspace.retry")) + '</button></main>';
            toast(error.message, "error");
            $('#retry').onclick = () => location.reload();
        }
        return;
    }
    const first = deskTickets()[0];
    selected = first?.id;
    detailTab = openTicketTab(first);
    document.querySelectorAll("[data-icon]").forEach(node => {
        node.innerHTML = navIcon(node.dataset.icon);
    });
    personal = loadPersonal(currentUser.username);
    mountFeatureNav($("#app-nav"), navIcon, esc);
    mountMySettings($(".side-bottom"), currentUser, {esc, roleLabel: (currentUser.roles || [currentUser.role]).map(id => roleNames[id] || id).join('، ')});
    syncWorkspaceTools = mountWorkspaceTools({esc, fa, icon: navIcon,
        read() {
            const views = visibleViews();
            const tickets = views.includes('inbox') ? deskTickets() : [];
            const ticket = view === 'inbox'
                ? (state.jiraDesk ? tickets.find(row => row.key === jiraOpenKey) : tickets.find(row => row.id === selected))
                : null;
            return {views, tickets, ticket, personal, name: currentUser.username,
                knowledge: views.includes('knowledge') ? state.knowledge : [],
                reminderCounts: reminderSummary(personal, now())};
        },
        openTicket: key => go('inbox', key),
        openView: go,
        openKnowledge: (title, verified = true) => {
            knowledge.filter = verified ? 'verified' : 'all';
            knowledge.query = title;
            knowledge.page = 0;
            return go('knowledge');
        },
        async openCase(key, tab) {
            await go('inbox', key);
            if (view === 'inbox' && deskTickets().some(row => row.key === key && row.id === selected)) {
                detailTab = tab;
                renderOpenTicket();
            }
        }
    });
    $(".shell").hidden = false;
    window.addEventListener("hashchange", () => { void applyRoute(); });
    if (!location.hash) history.replaceState(null, "", "#dashboard");
    await applyRoute();
    const url = new URL(location.href);
    const reviewConnection = url.searchParams.get("jira-review");
    if (reviewConnection) {
        url.searchParams.delete("jira-review");
        history.replaceState(null, "", url);
        const ticket = view === "inbox"
            ? deskTickets().find(t => t.jira && t.id === selected && url.hash.split("?")[0] === "#inbox/" + t.key)
            : null;
        const featureKey = !ticket && view === "inbox" && state.jiraDesk && jiraOpenKey;
        const resume = takeJiraReviewIntent(ticket || (featureKey ? {key: featureKey} : null), currentUser.username);
        if (reviewConnection === "connected" && resume && deskHelpers.canReviewJira) {
            try {
                if (ticket) await analyzeTicket(ticket, true);
                else await analyzeJiraFeature(featureKey, true);
            } catch (error) {
                toast(error.message, "error");
            }
        } else {
            toast(reviewMessage(reviewConnection === "connected" ? "connected" : "connectionFailed"),
                reviewConnection === "connected" ? "info" : "error");
        }
    }
    setInterval(pollState, 5000);
    setTimeout(() => startGuide(currentUser.username), 450);
}

applyTheme();
await initialize();
