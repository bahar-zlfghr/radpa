import {jiraDeskPage,jiraOptionsMarkup,renderJiraRows} from "./jira-desk.mjs";
import {phases} from "./labels.mjs";

// Owns cursor accumulation and async request revisions; routes own the active filters.
export function createJiraListWorkspace({api,read,deskTickets,helpers,esc,jiraMessage,toast,$}) {
    let jiraListRevision=0;
    let jiraListSource = newJiraListSource();
    let jiraListResult, jiraListError, jiraListPending = true;
    let jiraListWork = Promise.resolve();
    let jiraCatalog, jiraOptionsPending, jiraOptionStatus = "";

    function newJiraListSource() {
        return {cursor: null, finished: false, issues: [], keys: new Set(), cursors: new Set()};
    }

    function jiraRows() {
        return renderJiraRows(jiraListResult, read().page, jiraListPending, jiraListError, helpers, read().openKey);
    }

    function readJiraPage(cursor) {
        return api("GET", "/integrations/jira/desk" + (cursor ? "?cursor=" + encodeURIComponent(cursor) : ""));
    }

    function refreshJiraOptions() {
        const form = $("#jira-search-form");
        if (!form) return;
        for (const select of form.querySelectorAll("[data-jira-options]")) {
            const selected = read().draft[select.name] ?? "";
            select.innerHTML = jiraOptionsMarkup(jiraCatalog?.[select.name] ?? [], selected, esc, jiraMessage);
            select.value = selected;
        }
        $("#jira-option-status").textContent = jiraOptionStatus;
    }

    async function loadJiraOptions(force = false) {
        if (jiraOptionsPending || !force && jiraCatalog?.complete) return;
        jiraOptionsPending = true;
        jiraOptionStatus = jiraMessage("optionsLoading");
        const status = $("#jira-option-status");
        if (status) status.textContent = jiraOptionStatus;
        try {
            jiraCatalog = await api("GET", "/integrations/jira/desk/options");
            if (!jiraCatalog.complete && $("#jira-search-form")) toast(jiraMessage("optionsFailed"), "warning");
        } catch (error) {
            if ($("#jira-search-form")) toast(error.message, "error");
        } finally {
            jiraOptionsPending = false;
            jiraOptionStatus = "";
            refreshJiraOptions();
        }
    }

    function loadJiraList(reset = false) {
        if (reset) {
            jiraListSource = newJiraListSource();
        }
        const source = jiraListSource;
        const revision = ++jiraListRevision;
        const {filter,fields,page}=read();
        const desk={filter,fields,page};
        jiraListPending = true;
        jiraListError = null;
        if ($("#jira-desk-rows")) $("#jira-desk-rows").innerHTML = jiraRows();
        jiraListWork = jiraListWork.then(async () => {
            if (revision !== jiraListRevision) return;
            try {
                const local = new Map(deskTickets().map(ticket => [ticket.key, ticket]));
                const result = await jiraDeskPage(source, desk, local, readJiraPage);
                if (revision === jiraListRevision) jiraListResult = {...result, label: row => row.id ? phases[row.phase] ?? "—" : "—"};
            } catch (error) {
                if (revision === jiraListRevision) {
                    jiraListError = true;
                    if ($("#jira-desk-rows")) toast(error.message, "error");
                }
            } finally {
                if (revision === jiraListRevision) {
                    jiraListPending = false;
                    if ($("#jira-desk-rows")) $("#jira-desk-rows").innerHTML = jiraRows();
                }
            }
        });
        return jiraListWork;
    }

    return {rows:jiraRows,load:loadJiraList,loadOptions:loadJiraOptions,
    get source(){return jiraListSource;},get revision(){return jiraListRevision;},
    get catalog(){return jiraCatalog;},get optionStatus(){return jiraOptionStatus;}
    };
}
