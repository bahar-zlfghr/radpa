import {strict as assert} from "node:assert";
import {test} from "node:test";
import {deskSelection, deskWorkflow, nextAction, renderDesk, renderTicket} from "../../main/resources/static/desk.mjs";

const ticket = {
    id: "ticket-10", key: "RADPA-10", title: "Test", jira: true, phase: "support",
    fields: {}, missing: [], events: [], comments: [], evidence: [], suggestions: [],
};
const helpers = {
    esc: String, badge: t => t.phase, fa: String, date: String, now: () => 0,
    jiraMessage: String,
    evidenceCards: records => records.map(record => record.title).join(", "),
};

test("keeps the active case when it changes queues during an action", () => {
    const updated = {...ticket, phase: "handling", humanStarted: true};
    const next = {...ticket, id: "ticket-11", key: "RADPA-11"};
    const desk = {selected: ticket.id, filter: "attention", query: "", detailTab: "overview"};
    assert.equal(deskSelection([updated, next], desk).ticket.id, ticket.id);
    assert.deepEqual(deskSelection([updated, next], desk).visible.map(row => row.id), [next.id]);
    assert.equal(deskSelection([updated, next], desk, false).ticket.id, next.id);
    const view = renderDesk([updated, next], desk, helpers);
    assert.match(view, /data-action="resolve"/);
    assert.match(view, /این پرونده با فیلتر فعلی در صف نمایش داده نمی‌شود/);
});

test("shows one current workflow phase and adds follow-up only for cases that needed it", () => {
    assert.deepEqual(deskWorkflow(ticket).map(step => step.id), ["review", "handling", "result"]);
    const waiting = {...ticket, phase: "waiting", missing: ["sample"]};
    assert.equal(deskWorkflow(waiting).find(step => step.state === "current").id, "waiting");
    const waitingView = renderTicket(waiting, "overview", helpers);
    assert.equal((waitingView.match(/aria-current="step"/g) ?? []).length, 1);
    assert.match(waitingView, /data-tab="comments" data-next-tab>دیدن پاسخ‌ها/);
    const ready = {...ticket, phase: "ready", waitingSince: 12};
    assert.equal(nextAction(ready)[2], "start");
    assert.match(renderTicket(ready, "overview", helpers), /data-action="handover"/);
});

test("collects the suggestion, missing information and evidence under one panel", () => {
    const waiting = {...ticket, phase: "waiting", missing: ["username"],
        routeSuggestion: "Suggested route", evidence: [{title: "Matching case"}]};
    const view = renderTicket(waiting, "analysis", helpers);
    assert.match(view, /Suggested route/);
    assert.match(view, /Matching case/);
    assert.match(view, /شناسه کاربری/);
    const resolved = {...ticket, phase: "resolved", humanStarted: true};
    const result = renderTicket(resolved, "result", {...helpers,
        ticketResult: () => ({cause: "Recorded cause", solution: "Recorded action"})});
    assert.match(result, /Recorded cause/);
    assert.match(result, /Recorded action/);
    assert.doesNotMatch(result, /data-action="resolve"/);
});

test("ticket read access never renders write actions", () => {
    const readOnly = {...helpers, canWriteTicket: false};
    const handling = {...ticket, phase: 'handling', humanStarted: true};
    const view = renderTicket(handling, 'overview', readOnly);
    assert.match(view, /data-tab="analysis"/);
    assert.doesNotMatch(view, /data-action="resolve"|data-action="analyze"|data-action="reply"/);
    const local = {...ticket, jira: false, phase: 'support'};
    assert.doesNotMatch(renderTicket(local, 'comments', readOnly), /data-action="reply"/);
});
