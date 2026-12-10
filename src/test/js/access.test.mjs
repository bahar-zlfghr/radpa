import assert from 'node:assert/strict';
import test from 'node:test';
import {allowedViews, canPublishJiraLogs, hasPermission, passwordWithinBcryptLimit, roleIdPattern, roleNames, roleViews} from '../../main/resources/static/access.mjs';
import {renderDashboard} from '../../main/resources/static/dashboard.mjs';

test('role navigation stays within each role capability', () => {
    assert.deepEqual(roleViews.SYSTEM_ADMIN, ['dashboard', 'inbox', 'knowledge', 'evaluation', 'settings', 'users']);
    assert.deepEqual(roleViews.OPERATOR, ['dashboard', 'inbox', 'knowledge']);
    assert.deepEqual(roleViews.KNOWLEDGE_REVIEWER, ['dashboard', 'inbox', 'knowledge', 'evaluation']);
    assert.deepEqual(roleViews.JIRA_PUBLISHER, ['dashboard', 'inbox']);
    assert.equal(Object.keys(roleNames).length, 4);
});

test('SSO admin navigation does not expose local account management', () => {
    assert.ok(allowedViews('SYSTEM_ADMIN', 'oidc').includes('settings'));
    assert.ok(!allowedViews('SYSTEM_ADMIN', 'oidc').includes('users'));
});

test('local admin can manage accounts while unsupported roles fall back to dashboard only', () => {
    assert.ok(allowedViews('SYSTEM_ADMIN', 'local').includes('users'));
    assert.deepEqual(allowedViews('UNRECOGNIZED', 'local'), ['dashboard']);
});

test('server permissions override the legacy role, including an empty grant set', () => {
    const revokedAdmin = {role: 'SYSTEM_ADMIN', permissions: []};
    assert.deepEqual(allowedViews(revokedAdmin, 'local'), ['dashboard']);
    assert.equal(hasPermission(revokedAdmin, 'USERS_MANAGE'), false);
    assert.equal(canPublishJiraLogs(revokedAdmin), false);
});

test('custom roles expose only server-granted views in local and OIDC sessions', () => {
    const identity = {role: 'CUSTOM', roles: ['CUSTOM'], permissions: ['ROLES_MANAGE', 'KNOWLEDGE_REVIEW']};
    assert.deepEqual(allowedViews(identity, 'oidc'), ['dashboard', 'users']);
    assert.deepEqual(allowedViews(identity, 'local'), ['dashboard', 'users']);
    assert.equal(hasPermission(identity, 'KNOWLEDGE_REVIEW'), true);
    assert.equal(canPublishJiraLogs(identity), false);
});

test('ticket, evaluation, settings and Jira permissions remain independent', () => {
    const identity = {permissions: ['TICKETS_READ', 'EVALUATIONS_MANAGE', 'JIRA_PUBLISH']};
    assert.deepEqual(allowedViews(identity), ['dashboard', 'inbox', 'knowledge', 'evaluation']);
    assert.equal(canPublishJiraLogs(identity), true);
    assert.equal(hasPermission(identity, 'SETTINGS_MANAGE'), false);
});

test('dashboard management actions follow permissions, not the legacy role name', () => {
    const helpers = {esc: String, fa: String, badge: () => '', icon: () => '', knowledge: []};
    const adminView = renderDashboard([], {...helpers, identity: {role: 'CUSTOM', permissions: ['ROLES_MANAGE']}});
    assert.match(adminView, /data-nav="users"/);
    assert.doesNotMatch(adminView, /data-nav="settings"/);
    assert.doesNotMatch(adminView, /data-nav="inbox"/);
    const revokedView = renderDashboard([], {...helpers, identity: {role: 'SYSTEM_ADMIN', permissions: []}});
    assert.doesNotMatch(revokedView, /مدیریت سامانه/);
});

test('password form enforces BCrypt UTF-8 byte limit for ASCII and Persian input', () => {
    assert.ok(passwordWithinBcryptLimit('a'.repeat(72)));
    assert.ok(!passwordWithinBcryptLimit('a'.repeat(73)));
    assert.ok(passwordWithinBcryptLimit('پ'.repeat(36)));
    assert.ok(!passwordWithinBcryptLimit('پ'.repeat(37)));
});


test('role identifier pattern matches the server uppercase identifier contract', () => {
    const valid = new RegExp('^' + roleIdPattern + '$');
    assert.ok(valid.test('SUPPORT_LEAD'));
    assert.ok(valid.test('ABC'));
    assert.ok(!valid.test('SupportLead'));
    assert.ok(!valid.test('AB'));
    assert.ok(!valid.test('A'.repeat(81)));
});
