package ir.riton.radpa.application;

import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.persistence.TicketRepository;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Explicit service-account opt-in; a named analyst owns the effective outgoing policy. */
@Service
public final class JiraAutomation {
  private final RadpaService service;
  private final TicketRepository tickets;
  private final JiraMessageCoordinator coordinator;
  private final RbacService rbac;
  private final boolean enabled;
  private final String username;
  @org.springframework.beans.factory.annotation.Autowired private JiraTrainingSuggestions training;
  public JiraAutomation(RadpaService service, TicketRepository tickets, JiraMessageCoordinator coordinator,
      RbacService rbac, @Value("${radpa.jira.automation-enabled:false}") boolean enabled,
      @Value("${radpa.jira.automation-username:}") String username) {
    this.service=service; this.tickets=tickets; this.coordinator=coordinator;
    this.rbac=rbac; this.enabled=enabled; this.username=username;
  }
  public boolean enabled() {
    var actor = enabled && !username.isBlank() ? rbac.snapshot(username) : null;
    return actor != null && actor.permissions().containsAll(List.of("JIRA_READ", "TICKETS_WRITE", "JIRA_PUBLISH"));
  }
  public String actor() { return enabled() ? username : null; }

  public void onIntake(AtlassianJiraReader jira, IntakeIssue issue) {
    if (!enabled() || issue.closed()) return;
    var local = tickets.findByJiraIssueId(issue.id()).orElse(null);
    if (local == null || local.humanStarted || local.followupClosed || local.urgent) return;
    var grounded = service.groundedCustomerReview(local.id,
        new JiraTicketReview.Analysis(issue, "", "", List.of(), ""));
    coordinator.advance(jira, username, local.id, grounded);
    if (training != null) training.evaluate(jira, username, issue.summary().key());
  }
}
