import { strict as assert } from "node:assert";
import { test } from "node:test";
import { renderTicket } from "../src/main/resources/static/desk.mjs";
import { jiraLogView, jiraSettingsView, loadJiraStatus, publishJiraLog } from "../src/main/resources/static/jira.mjs";

test("settings can check Jira without listing issues", async () => {
    const calls = [];
    const api = async (method, path) => {
        calls.push([method, path]);
        return {configured: true, internalCommentsConfigured: true, reachable: true, logAutomatic: true};
    };
    const data = await loadJiraStatus(api, true);
    const settings = jiraSettingsView({data}, true, String);
    assert.deepEqual(calls, [["GET", "/integrations/jira/status?verify=true"]]);
    assert.match(settings, /خواندن از جیرا موفق بود/);
    assert.match(settings, /ثبت خلاصهٔ لاگ: خودکار/);
});

test("manual publishing uses the open desk case and automatic mode has no publish button", async () => {
    const calls = [];
    const api = async (...call) => calls.push(call);
    await publishJiraLog("case/1", api);
    assert.deepEqual(calls, [["POST", "/tickets/case%2F1/jira-log"]]);

    const status = {internalCommentsConfigured: true, logAutomatic: false};
    const ticket = {id: "case/1", jira: true, key: "RADPA-123", phase: "support", title: "Test", urgent: false};
    const helpers = {esc: String, badge: () => "", jiraDetail: () => ({data: {
        summary: {status: "To Do", title: "Test"}, projectType: "service_desk", browseUrl: "https://jira.example.test",
    }}), jiraLogPanel: (_, projectType) => jiraLogView({}, status, projectType, String)};
    assert.match(renderTicket(ticket, "logs", helpers), /data-action="jira-log-publish"\s*>/);
    assert.match(jiraLogView({}, status, "software", String), /jira-log-publish"\s+disabled/);
    assert.match(jiraLogView({}, {...status, logAutomatic: true}, "service_desk", String), /ثبت خلاصهٔ لاگ خودکار است/);
    assert.doesNotMatch(jiraLogView({}, {...status, logAutomatic: true}, "service_desk", String), /jira-log-publish/);
});
