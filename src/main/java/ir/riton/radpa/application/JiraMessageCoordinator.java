package ir.riton.radpa.application;

import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import org.springframework.stereotype.Service;

/** Acknowledgement always precedes clarification; policy remains specific to the analyst. */
@Service
public final class JiraMessageCoordinator {
  private final RadpaService tickets;
  private final JiraCustomerMessages messages;

  public JiraMessageCoordinator(RadpaService tickets, JiraCustomerMessages messages) {
    this.tickets = tickets;
    this.messages = messages;
  }

  public Outcome advance(AtlassianJiraReader jira, String username, String id, JiraTicketReview.Analysis analysis) {
    if (tickets.jiraHumanStarted(analysis.source().id()))
      return new Outcome(messages.current(analysis.source().id(), null), null);
    JiraCustomerMessages.Message current = null;
    JiraCustomerMessages.Draft draft = null;
    for (int step = 0; step < 2; step++) {
      draft = messages.draft(username, analysis);
      current = messages.current(analysis.source().id(), draft);
      if (draft == null || current.token() == null || draft.mode() != JiraCustomerMessages.Mode.AUTOMATIC) break;
      current = messages.send(jira, analysis.source().summary().key(), draft, true, draft.body());
      synchronize(analysis.source().id());
      if (current.status() != JiraCustomerMessages.Status.COMPLETE
          || draft.key().kind() != JiraCustomerMessages.Kind.ACKNOWLEDGEMENT) break;
    }
    return new Outcome(current, draft);
  }

  public void synchronize(String issueId) {
    tickets.confirmJiraClarification(issueId, messages.latestClarification(issueId));
  }

  public record Outcome(JiraCustomerMessages.Message message, JiraCustomerMessages.Draft draft) {}
}
