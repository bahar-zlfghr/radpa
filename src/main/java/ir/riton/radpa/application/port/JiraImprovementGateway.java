package ir.riton.radpa.application.port;

import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import java.util.List;

/** Jira capabilities required by this use case; implemented by the HTTP adapter. */
public interface JiraImprovementGateway extends JiraLinkGateway {
  List<RecurringSource> recurringSources(int days);

  String findIssueByLabel(String project, String label);

  String createImprovement(
      String project, String type, String product, List<String> keys, String label);

  IntakeIssue readForIntake(String key);

  void publishReviewNote(String key, String marker, String note);

  record RecurringSource(
      String id, String key, String title, String product, String customers, String project) {}
}
