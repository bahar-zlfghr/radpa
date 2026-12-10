export const roleViews = Object.freeze({
    SYSTEM_ADMIN: Object.freeze(["dashboard", "inbox", "knowledge", "evaluation", "settings", "users"]),
    OPERATOR: Object.freeze(["dashboard", "inbox", "knowledge"]),
    KNOWLEDGE_REVIEWER: Object.freeze(["dashboard", "inbox", "knowledge", "evaluation"]),
    JIRA_PUBLISHER: Object.freeze(["dashboard", "inbox"]),
});

export function canPublishJiraLogs(role) {
    return role === "SYSTEM_ADMIN" || role === "JIRA_PUBLISHER";
}

export const roleNames = Object.freeze({
    SYSTEM_ADMIN: 'مدیر سیستم',
    OPERATOR: 'اپراتور',
    KNOWLEDGE_REVIEWER: 'بازبین دانش',
    JIRA_PUBLISHER: 'ناشر Jira'
});

export function allowedViews(role, loginMode) {
    const views = roleViews[role] || ["dashboard"];
    return loginMode === 'oidc' ? views.filter(page => page !== 'users') : [...views];
}

export function passwordWithinBcryptLimit(password) {
    return new TextEncoder().encode(String(password ?? '')).length <= 72;
}
