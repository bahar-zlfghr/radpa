package ir.riton.radpa.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LocalApiFilterTest {
  @Test
  void operatorCanWorkTicketsButCannotManageUsersOrRunReviewerAndPublisherActions() {
    assertThat(allowed("/api/state", "GET", "OPERATOR")).isTrue();
    assertThat(allowed("/api/tickets", "POST", "OPERATOR")).isTrue();
    assertThat(allowed("/api/evaluations", "GET", "OPERATOR")).isFalse();
    assertThat(allowed("/api/integrations/jira/issues", "GET", "OPERATOR")).isFalse();
    assertThat(allowed("/api/tickets/t1/jira-log", "POST", "OPERATOR")).isFalse();
    assertThat(allowed("/api/admin/users", "GET", "OPERATOR")).isFalse();
  }

  @Test
  void knowledgeReviewerCanReviewAndEvaluateButCannotPublishJira() {
    assertThat(allowed("/api/knowledge/k1/review", "POST", "KNOWLEDGE_REVIEWER")).isTrue();
    assertThat(allowed("/api/knowledge/k1/revoke", "POST", "KNOWLEDGE_REVIEWER")).isTrue();
    assertThat(allowed("/api/evaluations", "POST", "KNOWLEDGE_REVIEWER")).isTrue();
    assertThat(allowed("/api/integrations/jira/log-comment", "POST", "KNOWLEDGE_REVIEWER")).isFalse();
    assertThat(allowed("/api/tickets/t1/jira-log", "POST", "KNOWLEDGE_REVIEWER")).isFalse();
    assertThat(allowed("/api/settings", "PUT", "KNOWLEDGE_REVIEWER")).isFalse();
  }

  @Test
  void jiraPublisherCanReviewJiraButCannotChangeKnowledgeOrAdminister() {
    assertThat(allowed("/api/integrations/jira/status", "GET", "JIRA_PUBLISHER")).isTrue();
    assertThat(allowed("/api/integrations/jira/issues", "GET", "JIRA_PUBLISHER")).isTrue();
    assertThat(allowed("/api/integrations/jira/issues/OPS-20", "GET", "JIRA_PUBLISHER")).isTrue();
    assertThat(allowed("/api/integrations/jira/log-comment", "POST", "JIRA_PUBLISHER")).isTrue();
    assertThat(allowed("/api/integrations/jira/log-comment", "GET", "JIRA_PUBLISHER")).isFalse();
    assertThat(allowed("/api/tickets/t1/jira-log", "POST", "JIRA_PUBLISHER")).isTrue();
    assertThat(allowed("/api/tickets/t1/jira-log", "GET", "JIRA_PUBLISHER")).isFalse();
    assertThat(allowed("/api/knowledge/k1/review", "POST", "JIRA_PUBLISHER")).isFalse();
    assertThat(allowed("/api/admin/users", "GET", "JIRA_PUBLISHER")).isFalse();
  }

  @Test
  void rejectsWrongMethodsUnknownRoutesAndUnknownRolesByDefault() {
    assertThat(allowed("/api/state", "POST", "OPERATOR")).isFalse();
    assertThat(allowed("/api/integrations/jira/issues/OPS-20", "POST", "JIRA_PUBLISHER")).isFalse();
    assertThat(allowed("/api/future-admin-action", "POST", "OPERATOR")).isFalse();
    assertThat(allowed("/api/state", "GET", "UNKNOWN_ROLE")).isFalse();
  }

  @Test
  void systemAdminHasAccessToAdminRoutes() {
    assertThat(allowed("/api/admin/users", "GET", "SYSTEM_ADMIN")).isTrue();
    assertThat(allowed("/api/settings", "PUT", "SYSTEM_ADMIN")).isTrue();
  }

  private static boolean allowed(String path, String method, String role) {
    return LocalApiFilter.allowed(path, method, role);
  }
}
