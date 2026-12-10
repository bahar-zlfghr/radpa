# GitHub Codespaces

Create a Codespace from the repository. The dev container starts the latest `origin/master` in a separate worktree and builds Radpa, Elasticsearch, and Kibana. It repeats this on every Codespace start or resume, so the app follows master after a Codespace restart. The app is forwarded on port 8781, Kibana on 5601, and Elasticsearch on 9200.

The app sidebar and login page show the release version, the first 12 characters of the Git commit, and the package build time in UTC. `/api/version` returns the full revision and timestamp.

Local demo accounts use `radpa-demo-only` for all four roles: `sysadmin`, `operator`, `reviewer`, and `publisher`. Set the matching `RADPA_*_PASSWORD` Codespaces secrets to override those demo passwords. Jira remains disconnected unless Jira environment secrets and the Jira intake settings are configured.

Each teammate can use a separate Codespace with isolated app and Elasticsearch data. Codespaces can suspend after inactivity, so this setup makes the latest master available when the Codespace starts or resumes; it does not provide a continuously running 24/7 service. GitLab is intentionally excluded from this lightweight environment because Radpa does not require it at runtime.
