package ir.riton.radpa.application.port;

import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import java.util.List;

/** Jira capabilities required by this use case; implemented by the HTTP adapter. */
public interface JiraReviewGateway extends JiraEvidenceGateway, JiraLinkGateway {
  List<String> supportReviewCandidates(String key, List<String> statuses, List<String> terms);
  List<String> developmentReviewCandidates(String key, List<String> statuses, List<String> terms);
  void publishReviewNote(String key, String marker, String note);
}
