package ir.riton.radpa.application.port;

import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import java.util.List;

/** Jira capabilities required by this use case; implemented by the HTTP adapter. */
public interface JiraLinkGateway {
  boolean hasRelatesTo(String source, String target);
  void createRelatesTo(String source, String sourceId, String target);
}
