import {strict as assert} from "node:assert";
import {test} from "node:test";
import {deskSelection, deskWorkflow, nextAction, renderDesk, renderJiraReview, renderTicket} from "../../main/resources/static/desk.mjs";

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

test("shows the delegated Jira review in the analysis tab", () => {
    const view = renderTicket(ticket, "analysis", {...helpers, reviewMessage: String,
        jiraReview: () => ({summary: "Reviewed Jira case", followUp: "",
            similar: [{key: "OTHER-22", url: "https://jira.example.test/browse/OTHER-22",
                reason: "Same failure", resolution: "Recorded fix"}], published: false})});
    assert.match(view, /Reviewed Jira case/);
    assert.match(view, /https:\/\/jira\.example\.test\/browse\/OTHER-22/);
    assert.match(view, /aria-label="مشاهدهٔ OTHER-22 در Jira"/);
    assert.match(view, /Recorded fix/);
});

test("shows support links with their Jira title and status in a completed Feature review", () => {
    const review = {summary: "Completed feature", supportLinks: true, similar: [{
        key: "SUP-22", url: "https://jira.example.test/browse/SUP-22",
        title: "Invoice save timeout", status: "Closed", reason: "Same failure at Save",
    }]};
    const view = renderJiraReview(review, String, String);
    assert.match(view, /<h4>supportLinks<\/h4>/);
    assert.match(view, /href="https:\/\/jira\.example\.test\/browse\/SUP-22"/);
    assert.match(view, /Invoice save timeout/);
    assert.match(view, /Closed/);
    assert.match(renderJiraReview({...review, similar: []}, String, String), /supportLinksEmpty/);
});

test("keeps the Radpa review available in every ticket phase", () => {
    for (const phase of ["new", "waiting", "ready", "support", "handling", "resolved"]) {
        const current = {...ticket, phase, humanStarted: ["handling", "resolved"].includes(phase)};
        const actions = (busy) => renderTicket(current, "overview", {...helpers, busyTicket: () => busy})
            .match(/<button[^>]+data-action="analyze"[^>]*>/g);
        assert.equal(actions(false)?.length, 1, phase);
        assert.doesNotMatch(actions(false)[0], /\bdisabled\b/, phase);
        assert.match(actions(true)[0], /\bdisabled\b/, phase);
    }
});

test("labels Radpa analysis separately from starting analyst work", () => {
    const active = {...ticket, phase: "handling", humanStarted: true};
    const view = renderTicket(active, "overview", helpers);
    const actions = view.match(/<div class="desk-next-actions">([\s\S]*?)<\/div>/)?.[1];
    assert.match(actions ?? "", /data-action="resolve"[\s\S]*data-action="analyze"/);
    assert.match(actions, /<span>تحلیل با ردپا<\/span>/);
    const newCase = renderTicket({...ticket, phase: "new", humanStarted: false, urgent: false}, "overview", helpers);
    assert.match(newCase, /data-action="start"[^>]+title="ثبت شروع رسیدگی توسط شما"/);
    assert.match(newCase, /<span>شروع رسیدگی کارشناس<\/span>/);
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

test("Jira review needs Jira access even when the analyst can write tickets", () => {
    const active = {...ticket, phase: "handling", humanStarted: true};
    const view = renderTicket(active, "overview", {...helpers, canWriteTicket: true, canReviewJira: false});
    assert.match(view, /data-action="resolve"/);
    assert.doesNotMatch(view, /data-action="analyze"/);
});

test("Software tickets expose customer message settings and receipts alongside JSM", () => {
    for (const projectType of ["software", "service_desk"]) {
        const view = renderTicket(ticket, "analysis", {...helpers, canReviewJira: true,
            jiraDetail: () => ({data: {projectType, summary: {title: "Test", status: "Open"}}}),
            jiraCustomerMessage: () => ({kind: "CLARIFICATION", status: "DRAFT", token: "token", body: "اطلاعات لازم"}),
            reviewMessage: String});
        assert.match(view, /jira-customer-message-form/);
        assert.match(view, /load-jira-message-settings/);
    }
    const unsupported = renderTicket(ticket, "analysis", {...helpers, canReviewJira: true,
        jiraDetail: () => ({data: {projectType: "business", summary: {title: "Test", status: "Open"}}}), reviewMessage: String});
    assert.doesNotMatch(unsupported, /jira-customer-message-form|load-jira-message-settings/);
});
