package ir.riton.radpa.application;

import ir.riton.radpa.configuration.JiraProcessingProperties;
import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import ir.riton.radpa.persistence.TicketRepository;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "radpa.jira.intake-enabled", havingValue = "true")
public final class JiraClosurePoller {
  private final TicketRepository tickets;
  private final AtlassianJiraReader jira;
  private final RadpaService service;
  private final Set<String> humanStatuses;
  private int page;

  public JiraClosurePoller(
      TicketRepository tickets,
      AtlassianJiraReader jira,
      RadpaService service,
      JiraProcessingProperties settings) {
    this.tickets = tickets;
    this.jira = jira;
    this.service = service;
    humanStatuses = Set.copyOf(settings.intakeHumanStatusIds());
  }

  @Scheduled(fixedDelayString = "${radpa.jira.closure-delay-ms:60000}", initialDelay = 60000)
  public void poll() {
    if (!jira.configured()) return;
    var batch = tickets.findAll(PageRequest.of(page, 25, Sort.by("createdAt").ascending()));
    page = batch.hasNext() ? page + 1 : 0;
    for (var t : batch)
      if (t.isJira())
        try {
          var live = jira.readForIntake(t.key, true);
          if (t.jiraIssueId.equals(live.id()))
            service.receiveJira(live, humanStatuses.contains(live.statusId()));
        } catch (RuntimeException failure) {
          org.slf4j.LoggerFactory.getLogger(getClass())
              .debug("A tracked Jira case could not be refreshed.");
        }
  }
}
