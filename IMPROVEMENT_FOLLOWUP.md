# Complete improvement follow-up

Branch master-improvement; local commits only. No push, merge, deployment or live integration activation.

1. Enumerate registered Spring API routes and enforce explicit permission mapping with real-filter allow/deny/anonymous regression checks.
2. Bind and validate integration settings as typed configuration; reject incomplete enabled automation/webhooks and clearly report dynamic owner permission problems.
3. Add a permission-protected processing-health API and dashboard card with last successful intake, backlog and ambiguous delivery counts; no source content or secrets.
4. Move training and recurring-proposal SQL/JSON into dedicated repositories without changing ownership, receipts or REST payloads.
5. Split main frontend behavior into feature modules through explicit helper dependencies; preserve branding and workflows.

Each section receives focused verification and its own local commit; full Java/frontend checks run at completion.

Stage 1: the registered-route suite passes 75 checks, including explicit permission coverage for every API mapping, anonymous/denied/allowed real-filter execution, secondary Jira permission and fail-closed unknown routes. Dynamic ticket actions are explicitly constrained in the route and each supported action is checked. Existing five RBAC integration checks and five legacy filter checks were also exercised during development. Public route exemptions are method-specific.
Stage 2: 91 focused checks passed. JiraProcessingProperties preserves environment keys, validates enabled intake/webhook/automation requirements without printing secrets, and is consumed by intake, webhook, handover and automation components. Disabled demo mode needs no external credentials. Runtime owner/account permissions are checked dynamically through readiness codes rather than being cached at startup.
