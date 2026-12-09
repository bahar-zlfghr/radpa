import { strict as assert } from "node:assert";
import { test } from "node:test";
import { jiraView, loadJiraStatus, refreshJiraIssues, runJiraAction } from "../src/main/resources/static/jira.mjs";

test("Jira polling refreshes the first page by GET and preserves paging and the last result", async t => {
  let time = 0;
  let title = "Initial ticket";
  let fail = false;
  const calls = [];
  t.mock.method(Date, "now", () => time);
  t.mock.method(globalThis, "fetch", () => {
    throw new Error("The view should use the supplied read API");
  });
  const api = async (method, path) => {
    calls.push({ method, path });
    if (path.endsWith("/status")) return { configured: true };
    if (path.endsWith("/issues")) {
      if (fail) throw new Error("Fixture Jira unavailable");
      return { issues: [{ key: "TEST-1", title, status: "Open" }], nextCursor: "two" };
    }
    if (path.endsWith("/issues?cursor=two")) {
      return { issues: [{ key: "TEST-2", title: "Second page", status: "Open" }] };
    }
    throw new Error("Unexpected route");
  };

  const render = () => jiraView(String, String, String);
  await loadJiraStatus(api, render);
  assert.match(render(), /Initial ticket/);
  time = 14999;
  await refreshJiraIssues(api, render);
  assert.equal(calls.length, 2);

  time = 15000;
  title = "Updated ticket";
  await Promise.all([refreshJiraIssues(api, render), refreshJiraIssues(api, render)]);
  assert.match(render(), /Updated ticket/);
  assert.equal(calls.length, 3);

  time = 30000;
  fail = true;
  await refreshJiraIssues(api, render);
  assert.match(render(), /Fixture Jira unavailable/);
  assert.match(render(), /Updated ticket/);

  time = 45000;
  fail = false;
  await refreshJiraIssues(api, render);
  assert.doesNotMatch(render(), /Fixture Jira unavailable/);

  await runJiraAction("next", null, api, render);
  time = 60000;
  await refreshJiraIssues(api, render);
  assert.match(render(), /Second page/);
  assert.equal(calls.length, 6);
  assert(calls.every(call => call.method === "GET"));
});
