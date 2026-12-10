package ir.riton.radpa.application.port;

import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import java.util.List;

/** Jira capabilities required by this use case; implemented by the HTTP adapter. */
public interface JiraTrainingGateway extends JiraEvidenceGateway {
  IntakeIssue readForIntake(String key, boolean includeNotificationFields);
  void requireWritable(String key, String expectedId);
  void publishReviewNote(String key, String marker, String note);
  boolean publishCustomerMessage(String key, String body);
  String publicCommentBody(String key, String commentId);
}
