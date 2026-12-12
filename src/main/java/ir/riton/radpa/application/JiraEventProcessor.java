package ir.riton.radpa.application;

import ir.riton.radpa.configuration.JiraProcessingProperties;
import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import java.util.Set;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public final class JiraEventProcessor {
  private final ProcessingCheckpoints checkpoints;
  private final JiraEventInbox inbox;
  private final AtlassianJiraReader jira;
  private final RadpaService service;
  private final JiraAutomation automation;
  private final JiraEmailNotifications email;
  private final Set<String> humanStatuses;

  @org.springframework.beans.factory.annotation.Autowired
  private ir.riton.radpa.persistence.TicketRepository tickets;

  public JiraEventProcessor(
      JiraEventInbox inbox,
      AtlassianJiraReader jira,
      RadpaService service,
      JiraAutomation automation,
      JiraEmailNotifications email,
      JiraProcessingProperties settings,
      ProcessingCheckpoints checkpoints) {
    this.checkpoints = checkpoints;
    this.inbox = inbox;
    this.jira = jira;
    this.service = service;
    this.automation = automation;
    this.email = email;
    humanStatuses = Set.copyOf(settings.intakeHumanStatusIds());
  }

  @Scheduled(fixedDelayString = "${radpa.jira.webhook-delay-ms:5000}", initialDelay = 5000)
  public void process() {
    if (!inbox.configured() || !jira.configured()) return;
    for (var event : inbox.due()) {
      String token = inbox.claim(event);
      if (token == null) continue;
      try {
        if (jira.inConfiguredScope(event.key())) {
          // Never apply event snapshots: re-read current source so out-of-order events cannot
          // revert state.
          var issue = jira.readForIntake(event.key(), true);
          service.receiveJira(issue, humanStatuses.contains(issue.statusId()));
          email.enqueue(issue, email.subscriptions());
          automation.onIntake(jira, issue);
        } else if (tickets != null) {
          var tracked = tickets.findByKey(event.key()).orElse(null);
          if (tracked != null) {
            var live = jira.readForIntake(event.key(), true);
            if (tracked.jiraIssueId.equals(live.id()))
              service.receiveJira(live, humanStatuses.contains(live.statusId()));
          }
        }
        inbox.finish(event, token, true);
        checkpoints.completed(ProcessingCheckpoints.Processor.JIRA_WEBHOOK, true);
      } catch (RuntimeException failure) {
        inbox.finish(event, token, false);
        checkpoints.completed(ProcessingCheckpoints.Processor.JIRA_WEBHOOK, false);
      }
    }
  }
}
