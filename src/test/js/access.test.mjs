import assert from 'node:assert/strict';
import test from 'node:test';
import {allowedViews, passwordWithinBcryptLimit, roleNames, roleViews} from '../../main/resources/static/access.mjs';

test('role navigation stays within each role capability', () => {
    assert.deepEqual(roleViews.SYSTEM_ADMIN, ['dashboard', 'inbox', 'knowledge', 'evaluation', 'jira', 'settings', 'users']);
    assert.deepEqual(roleViews.OPERATOR, ['dashboard', 'inbox', 'knowledge']);
    assert.deepEqual(roleViews.KNOWLEDGE_REVIEWER, ['dashboard', 'inbox', 'knowledge', 'evaluation']);
    assert.deepEqual(roleViews.JIRA_PUBLISHER, ['dashboard', 'inbox', 'jira']);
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

test('password form enforces BCrypt UTF-8 byte limit for ASCII and Persian input', () => {
    assert.ok(passwordWithinBcryptLimit('a'.repeat(72)));
    assert.ok(!passwordWithinBcryptLimit('a'.repeat(73)));
    assert.ok(passwordWithinBcryptLimit('پ'.repeat(36)));
    assert.ok(!passwordWithinBcryptLimit('پ'.repeat(37)));
});
