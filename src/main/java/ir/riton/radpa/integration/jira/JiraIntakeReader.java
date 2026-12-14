package ir.riton.radpa.integration.jira;

import java.net.URI;
import java.time.Instant;
import java.util.List;

/** Jira data needed for durable intake. Preview callers use the smaller JiraReader contract. */
public interface JiraIntakeReader extends JiraReader {
  IntakeIssue readForIntake(String key);

  default IntakeIssue readForIntake(String key, boolean includeNotificationFields) {
    return readForIntake(key);
  }

  static boolean supportsCustomerMessaging(String projectType) {
    return "service_desk".equals(projectType) || "software".equals(projectType);
  }

  record IntakeIssue(String id, Summary summary, String description, String statusId,
                     boolean closed, List<CustomerReply> replies, URI browseUrl, String projectType, Instant createdAt) {
    public IntakeIssue(String id, Summary summary, String description, String statusId, boolean closed,
        List<CustomerReply> replies, URI browseUrl, String projectType) {
      this(id, summary, description, statusId, closed, replies, browseUrl, projectType, Instant.EPOCH);
    }
  }

  record CustomerReply(String id, String author, String body, Instant created) {}
}
