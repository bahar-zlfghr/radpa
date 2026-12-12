import {strict as assert} from "node:assert";
import {test} from "node:test";
import {createKnowledgeWorkspace} from "../../main/resources/static/knowledge-workspace.mjs";
import {accessDirectory} from "../../main/resources/static/access-admin.mjs";
import {createAccessWorkspace} from "../../main/resources/static/access-workspace.mjs";
import {createSettingsWorkspace} from "../../main/resources/static/settings-workspace.mjs";
import {createJiraListWorkspace} from "../../main/resources/static/jira-list-workspace.mjs";

const esc = value => String(value ?? "").replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll('"', "&quot;");
const helpers = {esc, fa: String, date: String, icon: () => "", navIcon: () => "", message: String, jiraMessage: String};
const event = (selector, node) => ({target: {closest: value => value === selector ? node : null}});
const form = values => ({get: key => values[key] ?? null, getAll: key => [].concat(values[key] ?? []), has: key => Boolean(values[key])});

test("knowledge reads current state and permission after initialization, with isolated search state", () => {
    let state = {knowledge: [{id: "one", title: "<source>", problem: "problem", source: "source"}]};
    let identity = {permissions: []};
    const feature = createKnowledgeWorkspace({...helpers, getState: () => state, identity: () => identity});
    assert.match(feature.knowledgeRows(), /&lt;source>/);
    assert.doesNotMatch(feature.knowledgeRows(), /data-review=/);
    identity = {permissions: ["KNOWLEDGE_REVIEW"]};
    assert.match(feature.knowledgeRows(), /data-review="one"/);
    feature.query = "absent";
    assert.doesNotMatch(feature.knowledgeRows(), /data-review=/);
    state = {knowledge: [{id: "two", title: "absent", source: "new"}]};
    assert.match(feature.knowledgeRows(), /data-review="two"/);
    const other = createKnowledgeWorkspace({...helpers, getState: () => state, identity: () => identity});
    assert.equal(other.query, "");
});

test("knowledge review preserves evidence and version; evaluation holds out the source", async () => {
    const calls = [];
    let submit, refreshed = 0, view;
    const feature = createKnowledgeWorkspace({...helpers, getState: () => ({knowledge: []}), identity: () => ({permissions: []}),
        api: async (...args) => {calls.push(args); return [];}, refresh: async () => {refreshed++;}, field: () => "",
        modal: (title, body, callback) => {submit = callback;}, toast: () => {}, setView: value => {view = value;}});
    const source = {id: "held-out", version: 7, problem: "original description", title: "case"};
    feature.reviewModal(source);
    await submit(form({title: "approved", requirements: ["environment"], "evidence-environment": "direct quote", matchTerms: "a،b"}));
    assert.equal(calls[0][1], "/knowledge/held-out/review");
    assert.equal(calls[0][2].version, 7);
    assert.deepEqual(calls[0][2].fieldEvidence, {environment: "direct quote"});
    assert.deepEqual(calls[0][2].matchTerms, ["a", "b"]);
    assert.equal(refreshed, 1);
    feature.evaluationModal(source);
    await submit(form({title: "independent", expectedQuestions: ["environment"], expectedPhase: "waiting"}));
    assert.equal(calls[1][1], "/evaluations");
    assert.equal(calls[1][2].cases[0].heldOutSourceId, "held-out");
    assert.equal(view, "evaluation");
});

test("access loads only the directories permitted to the current identity", async () => {
    const calls = [];
    let permissions = ["ROLES_MANAGE"];
    const feature = createAccessWorkspace({...helpers, identity: () => ({permissions}), api: async (method, path) => {
        calls.push(path); return path === "/admin/roles" ? [{id: "CUSTOM", name: "Custom", permissions: []}] : [];
    }});
    await feature.loadAccessAdmin();
    assert.deepEqual(calls, ["/admin/roles", "/admin/permissions"]);
    assert.equal(feature.roles[0].id, "CUSTOM");
    calls.length = 0; permissions = ["USERS_MANAGE"];
    await feature.loadAccessAdmin();
    assert.deepEqual(calls, ["/admin/roles", "/admin/users"]);
    assert.equal(await feature.handleClick(event("unrelated", {})), false);
});

test("access role submission sends exact permissions and recovers after failure", async () => {
    const calls = [], notices = [];
    let fail = true;
    const button = {disabled: false};
    const target = {matches: selector => selector === "#role-create-form", querySelector: () => button};
    const feature = createAccessWorkspace({...helpers, identity: () => ({permissions: ["ROLES_MANAGE"]}),
        readForm: () => form({id: "custom", name: " Custom role ", permissions: ["PROCESSING_READ"]}),
        api: async (...args) => {calls.push(args); if(fail) throw Error("failed"); return [];},
        render: () => {}, toast: (...args) => notices.push(args)});
    let prevented = false;
    assert.equal(await feature.handleSubmit({target, preventDefault: () => {prevented = true;}}), true);
    assert.equal(prevented, true);
    assert.equal(button.disabled, false);
    assert.deepEqual(notices[0], ["failed", "error"]);
    fail = false;
    await feature.handleSubmit({target, preventDefault: () => {}});
    assert.deepEqual(calls[1], ["POST", "/admin/roles", {id: "CUSTOM", name: "Custom role", permissions: ["PROCESSING_READ"]}]);
    assert.equal(button.disabled, false);
});

test("settings permissions remain dynamic and email preferences preserve filters", async () => {
    let permissions = [], submit;
    const calls = [];
    const feature = createSettingsWorkspace({...helpers, getState: () => ({settings: {waitMinutes: 45}}), identity: () => ({permissions}),
        emailMessage: String, document: {querySelectorAll: () => []}, toast: () => {}, modal: (title, body, fn) => {submit = fn;},
        api: async (...args) => {
            calls.push(args);
            if(args[1] === "/jira-email/settings" && args[0] === "GET") return {configured: false, preferences: {filters: {}, subject: "<subject>", body: "body"}};
            return args[1].endsWith("options") ? {complete: true} : [];
        }});
    assert.equal(feature.settingsView(), "");
    permissions = ["JIRA_READ"];
    assert.match(feature.settingsView(), /jira-email-settings/);
    assert.doesNotMatch(feature.settingsView(), /settings-form/);
    permissions.push("SETTINGS_MANAGE");
    assert.match(feature.settingsView(), /value="45"/);
    await feature.openJiraEmailSettings();
    await submit(form({enabled: true, email: "test@example.invalid", subject: "subject", body: "body", customers: "customer"}));
    const write = calls.find(([method]) => method === "PUT");
    assert.equal(write[1], "/jira-email/settings");
    assert.equal(write[2].filters.customers, "customer");
});

test("Jira list ignores an obsolete response after reset and exposes the latest result", async () => {
    let resolveOld, startOld;
    const started = new Promise(resolve => {startOld = resolve;});
    let calls = 0;
    const row = {key: "NEW-2", title: "new", product: "A"};
    const feature = createJiraListWorkspace({...helpers, read: () => ({page: 0, filter: "all", fields: {}, draft: {}}),
        deskTickets: () => [], helpers, $: () => null, toast: () => {}, api: async () => {
            calls++;
            if(calls === 1) {startOld(); return new Promise(resolve => {resolveOld = resolve;});}
            return {issues: [row]};
        }});
    const first = feature.load();
    await started;
    const latest = feature.load(true);
    resolveOld({issues: [{key: "OLD-1", title: "old"}]});
    await first; await latest;
    assert.deepEqual(feature.source.issues.map(issue => issue.key), ["NEW-2"]);
    assert.match(feature.rows(), /NEW-2/);
    assert.doesNotMatch(feature.rows(), /OLD-1/);
});

test("role editing keeps processing and newly registered permissions visible and selected", () => {
    const permissions = [{key: "PROCESSING_READ", label: "سلامت پردازش"}, {key: "FUTURE_READ", label: "<future>"}];
    const html = accessDirectory({...helpers, identity: {permissions: ["ROLES_MANAGE"]}, users: [],
        screen: {tab: "roles", selected: "CUSTOM"}, permissions,
        roles: [{id: "CUSTOM", name: "Custom", permissions: permissions.map(item => item.key)}]});
    assert.match(html, /value="PROCESSING_READ" checked/);
    assert.match(html, /value="FUTURE_READ" checked/);
    assert.match(html, /&lt;future>/);
});
