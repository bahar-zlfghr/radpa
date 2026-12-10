# GitHub Codespaces

Each Codespace runs the newest commit on `origin/master` in a separate runtime worktree when it starts or resumes. The startup script pulls the GHCR image tagged with that exact master commit. If the image has not been published yet, it builds the same commit locally. The source checkout remains available for development.

The app is forwarded on port 8781, Kibana on 5601, and Elasticsearch on 9200. APM Server listens on 8200. The app sidebar and login page show the release version, the first 12 characters of the Git commit, and the build time in UTC; `/api/version` returns the full revision and timestamp.

The demo logins are `sysadmin / sysadmin-demo-only`, `operator / operator-demo-only`, `reviewer / reviewer-demo-only`, and `publisher / publisher-demo-only`. Set the matching `RADPA_*_PASSWORD` Codespaces secrets to override them. These defaults are only for evaluation.

To connect the app to the existing Jira web site, set these Codespaces secrets: `RADPA_JIRA_BASE_URL`, `RADPA_JIRA_USERNAME` (or `JIRA_EMAIL`), and `JIRA_API_TOKEN`. Optionally set `RADPA_JIRA_JQL` and `RADPA_JSM_URL`. No Jira or Oracle container is started here. Jira intake and automatic comments remain disabled by default; set `RADPA_JIRA_INTAKE_ENABLED=true` only when the intended project and workflow are configured.

Do not put secret values in Git, this file, logs, or Notion. Codespaces may suspend after inactivity, so the latest master is available when the Codespace starts or resumes; this is not a continuously running 24/7 service. Each teammate can use a separate Codespace with isolated app and Elasticsearch data.
