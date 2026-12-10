export const roleIdPattern = "[A-Z][A-Z0-9_]{2,79}";

export const roleViews = Object.freeze({
    SYSTEM_ADMIN: Object.freeze(["dashboard", "inbox", "knowledge", "evaluation", "settings", "users"]),
    OPERATOR: Object.freeze(["dashboard", "inbox", "knowledge"]),
    KNOWLEDGE_REVIEWER: Object.freeze(["dashboard", "inbox", "knowledge", "evaluation"]),
    JIRA_PUBLISHER: Object.freeze(["dashboard", "inbox"]),
});

const legacyPermissions = Object.freeze({
    SYSTEM_ADMIN: ["USERS_MANAGE", "ROLES_MANAGE", "SETTINGS_MANAGE", "TICKETS_READ", "TICKETS_WRITE", "KNOWLEDGE_REVIEW", "EVALUATIONS_MANAGE", "JIRA_READ", "JIRA_PUBLISH"],
    OPERATOR: ["TICKETS_READ", "TICKETS_WRITE", "JIRA_READ"],
    KNOWLEDGE_REVIEWER: ["TICKETS_READ", "TICKETS_WRITE", "JIRA_READ", "KNOWLEDGE_REVIEW", "EVALUATIONS_MANAGE"],
    JIRA_PUBLISHER: ["TICKETS_READ", "TICKETS_WRITE", "JIRA_READ", "JIRA_PUBLISH"],
});

export function hasPermission(identity, permission) {
    if (identity && typeof identity === 'object' && Array.isArray(identity.permissions)) {
        return identity.permissions.includes(permission);
    }
    const role = typeof identity === 'string' ? identity : identity?.role;
    return (legacyPermissions[role] || []).includes(permission);
}

export function canPublishJiraLogs(identity) {
    return hasPermission(identity, 'JIRA_PUBLISH');
}

export const roleNames = Object.freeze({
    SYSTEM_ADMIN: 'مدیر سیستم',
    OPERATOR: 'اپراتور',
    KNOWLEDGE_REVIEWER: 'بازبین دانش',
    JIRA_PUBLISHER: 'ناشر Jira'
});

export function allowedViews(identity, loginMode) {
    // A session permissions list is authoritative, including an empty one.
    const role = typeof identity === 'string' ? identity : identity?.role;
    if (!(identity && typeof identity === 'object' && Array.isArray(identity.permissions))) {
        const views = roleViews[role] || ["dashboard"];
        return loginMode === 'oidc' ? views.filter(page => page !== 'users') : [...views];
    }
    const views = ['dashboard'];
    if (hasPermission(identity, 'TICKETS_READ')) views.push('inbox', 'knowledge');
    if (hasPermission(identity, 'EVALUATIONS_MANAGE')) views.push('evaluation');
    if (hasPermission(identity, 'SETTINGS_MANAGE')) views.push('settings');
    if (hasPermission(identity, 'USERS_MANAGE') || hasPermission(identity, 'ROLES_MANAGE')) views.push('users');
    return views;
}

export function passwordWithinBcryptLimit(password) {
    return new TextEncoder().encode(String(password ?? '')).length <= 72;
}
