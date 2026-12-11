import {strict as assert} from "node:assert";
import {reminderTimestamp} from "../../main/resources/static/persian-calendar.mjs";
import {test} from "node:test";
import {featureEnabled, featureViews} from "../../main/resources/static/features.mjs";
import {addNote, addReminder, reminderSummary, toggleSaved} from "../../main/resources/static/personal.mjs";

const memory = values => ({getItem: key => values[key] ?? null});

test("feature views follow permissions and flags", () => {
    const operator = {permissions: ["TICKETS_READ"]};
    assert.deepEqual(featureViews(operator, {}, memory({})), ["notes", "reminders", "saved"]);
    assert.deepEqual(featureViews({permissions: ["ROLES_MANAGE"]}, {}, memory({})), ["system"]);
    assert.deepEqual(featureViews(operator, {notes: false}, memory({})), ["reminders", "saved"]);
    assert.equal(featureEnabled("notes", {notes: false}, memory({"radpa:flags": '{"notes": true}'})), true);
    assert.deepEqual(featureViews({permissions: []}, {}, memory({})), []);
});

test("personal desk keeps notes, reminders and saved requests", () => {
    let personal = {notes: [], reminders: [], saved: []};
    personal = addNote(personal, "  ", "");
    assert.equal(personal.notes.length, 0);
    personal = addNote(personal, "یادداشت", "CINS-1");
    assert.equal(personal.notes[0].ticketKey, "CINS-1");
    const now = new Date(2026, 0, 1, 10).getTime();
    personal = addReminder(personal, "دیروز", now - 3_600_000);
    personal = addReminder(personal, "امروز", now + 3_600_000);
    assert.deepEqual(reminderSummary(personal, now), {today: 1, overdue: 1});
    personal = toggleSaved(toggleSaved(personal, "CINS-2"), "CINS-3");
    assert.deepEqual(toggleSaved(personal, "CINS-2").saved, ["CINS-3"]);
});

test("converts Persian reminder dates to the intended local time and rejects invalid days", () => {
    assert.equal(reminderTimestamp("1403-1-1", "14:25"), new Date(2024, 2, 20, 14, 25).getTime());
    assert.equal(reminderTimestamp("1403-12-30"), new Date(2025, 2, 20, 9).getTime());
    assert.equal(reminderTimestamp("1402-12-30"), null);
    assert.equal(reminderTimestamp("1403-7-31"), null);
    assert.equal(reminderTimestamp("1403-1-1", "24:05"), null);
    assert.equal(reminderTimestamp(""), null);
});
