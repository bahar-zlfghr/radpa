# Jira MCP server tradeoffs for the Radpa MVP

**Decision.** Keep Radpa’s Java Jira reader for the MVP. The first assistant feature should help an operator understand a selected ticket and draft a Persian follow-up when information is missing. The reader already retrieves ticket details and comments. The next step is to connect that context to the assistant. [Radpa Jira reader](src/main/java/ir/riton/radpa/integration/jira/AtlassianJiraReader.java)

## What MCP would add

- **Interactive search.** An MCP-capable assistant can use JQL to find related issues, open a result, and inspect its comments. Other MCP clients can reuse the same tools.
- **Issue actions.** The server exposes tools to create and update issues and post ordinary comments. These could support a future workflow where an operator asks the assistant to act on a ticket. [MCP tools in v1.0.0](https://github.com/anudeepd/atlassian-jira-dc-go-mcp/blob/v1.0.0/main.go#L536-L590)

## What replacing the reader would cost

- **Incomplete comment history.** The MCP search tool supports pagination, but the comment tool accepts only the issue key and an optional expansion. If Jira returns a partial page, the assistant could miss a later customer reply and ask an answered question. Radpa’s intake reads every page and filters for public, unrestricted replies from the reporter. [MCP read handlers](https://github.com/anudeepd/atlassian-jira-dc-go-mcp/blob/v1.0.0/main.go#L289-L388)
- **Narrower connection support.** The server targets Jira Data Center REST v2 with bearer authentication. Radpa also handles Cloud v3 search cursors, Basic authentication, and unauthenticated connections.
- **Internal notes need a separate path.** The MCP comment tool posts an ordinary issue comment and exposes no Jira Service Management internal-note flag. Using it to publish internal evidence could make that evidence visible to a customer. [Comment handler](https://github.com/anudeepd/atlassian-jira-dc-go-mcp/blob/v1.0.0/main.go#L390-L424)
- **More integration work.** Radpa would need to run the Go server and adapt its MCP responses to the Java interfaces used by the desk and scheduled intake. Connecting the assistant to the current reader avoids that dependency.

## When to reconsider

Revisit MCP when operators need conversational search across tickets or several AI clients need shared Jira tools. It can coexist with the reader. Before replacing intake, verify that a public reporter reply on a later page is imported exactly once and that a restricted comment on the same ticket is excluded.
