# GitLab CE and MCP setup

GitLab CE starts with the rest of the local demo stack by default.

1. Start the stack with `docker compose up --build -d`.
2. Open `http://127.0.0.1:8929`. Immediately after first boot, obtain the initial root password with `docker compose exec gitlab grep 'Password:' /etc/gitlab/initial_root_password`. GitLab removes that file after the first restart that occurs after 24 hours.
3. Create a private project for the Radpa code. Use a read-only role/token for code review. Do not put credentials in the repository.
4. Add the self-managed GitLab MCP endpoint to Codex: `codex mcp add GitLab --url http://127.0.0.1:8929/api/v4/mcp`, then authenticate with `codex mcp login GitLab` and approve the OAuth request in the browser.

The MCP endpoint is provided by GitLab itself; it exposes the connected user's authorized repository tools. Keep the GitLab project private and grant the MCP identity read-only access for the first version. GitLab's MCP endpoint is `/api/v4/mcp` ([official documentation](https://docs.gitlab.com/user/model_context_protocol/mcp_server/)).

GitLab needs several minutes and substantial memory on first boot; GitLab's single-node requirements list 8 GB as a workable minimum for memory-constrained environments. The service publishes only loopback ports: HTTP `8929` and SSH `2424`. Its configuration, logs, and repository data persist in Docker volumes. The application code does not write to GitLab; code inspection happens through the MCP connection. Jira and Oracle are not part of this Compose stack; keep their existing VirtualBox configuration separate.
