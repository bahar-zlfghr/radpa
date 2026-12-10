package ir.riton.radpa.application.port;

import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import java.util.List;

/** Jira capabilities required by this use case; implemented by the HTTP adapter. */
public interface JiraEvidenceGateway {
  ReviewIssue reviewIssue(String key);

  record ReviewIssue(IntakeIssue issue, List<String> comments) {}
}
