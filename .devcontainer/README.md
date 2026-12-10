# GitHub Codespaces

Create a Codespace for this repository's `master` branch. The Java 21 dev container starts Elasticsearch and Kibana automatically. GitLab is intentionally excluded from this lightweight test environment because the Radpa application does not require it at runtime.

In the Codespaces terminal, run Radpa:

```bash
RADPA_ELASTIC_URL=http://host.docker.internal:9200 \
RADPA_SYSTEM_ADMIN_PASSWORD=sysadmin-demo-only \
RADPA_JIRA_PUBLISHER_PASSWORD=publisher-demo-only \
bash ./mvnw spring-boot:run
```

Open the forwarded application port 8781. Kibana is on port 5601. The demo logins are `sysadmin / sysadmin-demo-only` and `publisher / publisher-demo-only`. These credentials are for temporary evaluation only; do not use real customer data.

Each teammate creates their own Codespace from the repository. This gives each tester an isolated copy of the app and data. To stop the supporting services, run `docker compose down` in the Codespaces terminal.
