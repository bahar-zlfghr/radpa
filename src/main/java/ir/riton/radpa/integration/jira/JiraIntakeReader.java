package ir.riton.radpa.integration.jira;

import java.net.URI;
import java.time.Instant;
import java.util.List;

/** Jira data needed for durable intake. Preview callers use the smaller JiraReader contract. */
public interface JiraIntakeReader extends JiraReader {
  IntakeIssue readForIntake(String key);

  record IntakeIssue(String id, Summary summary, String description, String statusId,
                     boolean closed, List<CustomerReply> replies, URI browseUrl, String projectType) {}

  record CustomerReply(String id, String author, String body, Instant created) {}
}
