import {strict as assert} from "node:assert";
import {readFileSync} from "node:fs";
import {test} from "node:test";
import {jiraReviewConnectUrl, takeJiraReviewIntent} from "../../main/resources/static/jira.mjs";
import {jiraDeskPage, renderJiraDesk, renderJiraRows} from "../../main/resources/static/jira-desk.mjs";

const properties = readFileSync(new URL("../../main/resources/messages/jira-desk.properties", import.meta.url), "utf8");
const messages = new Map(properties.trim().split(/\r?\n/).map(line => line.split("=")));
const helpers = {esc: String, jiraMessage: key => messages.get(key)};

test("resumes the pending Jira review once for the same ticket and user", () => {
    const data = new Map();
    const storage = {setItem: (key, value) => data.set(key, value), getItem: key => data.get(key),
        removeItem: key => data.delete(key)};
    const ticket = {key: "RADPA-9"};
    assert.equal(jiraReviewConnectUrl(ticket, "operator", storage), "/jira-review/connect?ticket=RADPA-9");
    assert.equal(takeJiraReviewIntent(ticket, "operator", storage), true);
    assert.equal(takeJiraReviewIntent(ticket, "operator", storage), false);

    jiraReviewConnectUrl(ticket, "operator", storage);
    assert.equal(takeJiraReviewIntent({key: "RADPA-10"}, "operator", storage), false);
    jiraReviewConnectUrl(ticket, "operator", storage);
    assert.equal(takeJiraReviewIntent(ticket, "another-user", storage), false);
    jiraReviewConnectUrl(ticket, "operator", storage);
    const [key, value] = data.entries().next().value;
    data.set(key, JSON.stringify({...JSON.parse(value), expiresAt: Date.now() - 1}));
    assert.equal(takeJiraReviewIntent(ticket, "operator", storage), false);
});

test("reads ten Jira issues at a time and filters across Jira pages", async () => {
    const newSource = () => ({cursor: null, finished: false, issues: [], keys: new Set(), cursors: new Set()});
    const issues = Array.from({length: 32}, (_, index) => ({
        key: "TEST-" + (index + 1), title: "Test", customers: index >= 10 ? "مشتری آزمایشی" : "",
        product: index >= 10 ? "صدور" : "مشتری آزمایشی",
        ...(index === 0 ? {customers: "مشتری آزمایشی ویژه", product: "صدور"} : {}),
    }));
    const local = new Map(issues.map(issue => [issue.key, {phase: "waiting"}]));
    const calls = [];
    async function read(cursor) {
        calls.push(cursor);
        const start = Number(cursor ?? 0);
        return {issues: issues.slice(start, start + 10), nextCursor: start + 10 < issues.length ? String(start + 10) : null};
    }
    const first = await jiraDeskPage(newSource(), {page: 0, filter: "all", fields: {}}, local, read);
    assert.equal(first.rows.length, 10);
    assert.deepEqual(calls, [null]);
    const filtered = newSource();
    const criteria = {page: 0, filter: "waiting", fields: {customers: "مشتری آزمایشی", product: "صدور"}};
    const found = await jiraDeskPage(filtered, criteria, local, read);
    assert.equal(found.rows[0].key, "TEST-11");
    assert.equal(found.rows.length, 10);
    assert.equal(found.next, true);
    const last = await jiraDeskPage(filtered, {...criteria, page: 2}, local, read);
    assert.deepEqual(last.rows.map(row => row.key), ["TEST-31", "TEST-32"]);
    assert.equal(last.next, false);
});

test("renders distinct Jira search fields with an explicit submit", () => {
    const options = {product: ["صدور"], customers: ["باران"]};
    const html = renderJiraDesk({filter: "all", draft: {product: "صدور", labels: "radpa-demo", filter: "waiting"}, options}, "", helpers);
    assert.match(html, /<form id="jira-search-form"/);
    for (const name of ["product", "type", "project", "customers", "status"])
        assert.match(html, new RegExp('<select[^>]+name="' + name + '"'));
    assert.match(html, /value="صدور" selected/);
    assert.match(html, /<input[^>]+name="priority"/);
    assert.match(html, /<input[^>]+name="labels"[^>]+value="radpa-demo"/);
    assert.match(html, /<option value="باران">باران<\/option>/);
    assert.match(html, /value="waiting" selected/);
    assert.match(html, /type="submit" class="primary">جست‌وجو/);
    assert.doesNotMatch(html, /data-action="jira-(?:assistance|closures|email-settings)"/);
});

test("combines a full label match with the product filter before pagination", async () => {
    const issues = Array.from({length: 24}, (_, index) => ({
        key: "TEST-" + (index + 1), title: "Test", product: "CINS",
        labels: index < 10 ? ["radpa-demo-extra"] : ["unrelated", "radpa-demo"],
    }));
    issues[0].labels = undefined;
    issues[10].product = "Other";
    const source = {cursor: null, finished: false, issues: [], keys: new Set(), cursors: new Set()};
    const desk = {page: 0, filter: "all", fields: {product: "CINS", labels: " RADPA-DEMO "}};
    const read = async cursor => {
        const start = Number(cursor ?? 0);
        const end = start + 10;
        return {issues: issues.slice(start, end), nextCursor: end < issues.length ? String(end) : null};
    };

    const first = await jiraDeskPage(source, desk, new Map(), read);
    assert.deepEqual(first.rows.map(row => row.key), issues.slice(11, 21).map(row => row.key));
    assert.equal(first.next, true);
    const second = await jiraDeskPage(source, {...desk, page: 1}, new Map(), read);
    assert.deepEqual(second.rows.map(row => row.key), issues.slice(21).map(row => row.key));
    assert.equal(second.next, false);

    const html = renderJiraRows({...second, label: () => "در صف"}, 1, false, false, {...helpers, fa: String}, "TEST-22");
    assert.match(html, /<dt>برچسب‌های Jira<\/dt>/);
    assert.match(html, /data-jira-open="TEST-22" aria-pressed="true"/);
    assert.match(html, /data-jira-open="TEST-23" aria-pressed="false"/);
    assert.match(html, /<bdi class="jira-label">unrelated<\/bdi> <bdi class="jira-label">radpa-demo<\/bdi>/);
});

test("keeps a Jira list retry action after the popup is gone", () => {
    const html = renderJiraRows(null, 1, false, true, helpers);
    assert.match(html, /data-jira-list-retry>تلاش دوباره/);
    assert.doesNotMatch(html, /role="alert"/);
});

test("keeps completed Jira requests in the all queue but out of attention", async () => {
    const source = {issues: [], cursor: null, finished: false, keys: new Set(), cursors: new Set()};
    const read = async () => ({issues: [
        {key: "TEST-1", title: "Open"},
        {key: "TEST-2", title: "Waiting"},
        {key: "TEST-3", title: "Closed remotely", closed: true},
    ]});
    const local = new Map([
        ["TEST-2", {id: "waiting", phase: "waiting"}],
        ["TEST-3", {id: "old", phase: "new"}],
    ]);
    const attention = await jiraDeskPage(source, {page: 0, filter: "attention"}, local, read);
    const all = await jiraDeskPage(source, {page: 0, filter: "all"}, local, read);
    assert.deepEqual(attention.rows.map(row => row.key), ["TEST-1"]);
    assert.deepEqual(all.rows.map(row => row.key), ["TEST-1", "TEST-2", "TEST-3"]);
});
