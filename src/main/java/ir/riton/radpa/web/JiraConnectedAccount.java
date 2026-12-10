package ir.riton.radpa.web;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraReview;

import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import ir.riton.radpa.integration.jira.JiraReviewAuthorization;
import ir.riton.radpa.integration.jira.JiraReviewAuthorization.Grant;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Resolves the current analyst's active Jira grant; never falls back to a server account. */
@Component
public final class JiraConnectedAccount {
  // Retain the existing session key across the extraction.
  static final String ACCESS = "ir.riton.radpa.web.JiraReviewController.access";
  private final JiraReviewAuthorization authorization;

  public JiraConnectedAccount(JiraReviewAuthorization authorization) {
    this.authorization = authorization;
  }

  public AtlassianJiraReader connectedReader(HttpServletRequest request) {
    return authorization.reader(requireGrant(request.getSession(false)));
  }

  public Grant requireGrant(HttpSession session) {
    if (!authorization.configured())
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, jiraReview("unavailable"));
    var grant = grant(session);
    if (grant == null)
      throw new ResponseStatusException(
          HttpStatus.PRECONDITION_REQUIRED, jiraReview("connectRequired"));
    return grant;
  }

  public Grant grant(HttpSession session) {
    if (session == null
        || !Boolean.TRUE.equals(session.getAttribute(SessionController.SIGNED_IN))
        || !(session.getAttribute(ACCESS) instanceof Grant grant)
        || !grant.active()) return null;
    return grant;
  }
}
