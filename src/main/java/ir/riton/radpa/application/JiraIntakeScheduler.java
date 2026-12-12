package ir.riton.radpa.application;

import ir.riton.radpa.application.evidence.CaptureJiraEvidence;
import ir.riton.radpa.configuration.JiraProcessingProperties;
import ir.riton.radpa.integration.jira.JiraIntakeReader;
import ir.riton.radpa.integration.jira.JiraInternalComment;
import java.util.HashSet;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@ConditionalOnProperty(name = "radpa.jira.intake-enabled", havingValue = "true")
public class JiraIntakeScheduler {
  private static final Logger LOG = LoggerFactory.getLogger(JiraIntakeScheduler.class);
  private final JiraIntakeReader reader;
  private final RadpaService service;
  private final List<String> humanStatusIds;
  private final JiraInternalComment logComments;
  private final CaptureJiraEvidence capture;
  private final JiraEmailNotifications email;
  private final boolean logAutomatic;
  private final String readerUrl;
  private final ProcessingCheckpoints checkpoints;
  private volatile boolean ready;
  @org.springframework.beans.factory.annotation.Autowired private JiraAutomation automation;

  public JiraIntakeScheduler(
      List<JiraIntakeReader> readers,
      RadpaService service,
      JiraInternalComment logComments,
      CaptureJiraEvidence capture,
      JiraEmailNotifications email,
      JiraProcessingProperties settings,
      ProcessingCheckpoints checkpoints) {
    this.checkpoints = checkpoints;
    String provider = settings.provider();
    this.reader =
        readers.stream()
            .filter(adapter -> provider.equals(adapter.provider()))
            .findFirst()
            .orElseThrow(
                () ->
                    new IllegalArgumentException(
                        "The selected Jira provider does not support intake."));
    this.service = service;
    this.humanStatusIds = settings.intakeHumanStatusIds();
    this.logComments = logComments;
    this.capture = capture;
    this.email = email;
    this.logAutomatic = settings.logAutomatic();
    this.readerUrl = settings.baseUrl();
  }

  @EventListener(ApplicationReadyEvent.class)
  public void ready() {
    ready = true;
  }

  @Scheduled(fixedDelayString = "${radpa.jira.intake-delay-ms:10000}")
  public void poll() {
    if (!ready || !reader.configured()) return;

    String cursor = null;
    var visitedCursors = new HashSet<String>();
    var seenKeys = new HashSet<String>();
    var subscriptions = email.subscriptions();
    boolean failed = false;
    try {
      do {
        var page = reader.list(cursor);
        for (var summary : page.issues()) {
          if (!seenKeys.add(summary.key())) continue;
          try {
            var issue = reader.readForIntake(summary.key(), true);
            service.receiveJira(issue, humanStatusIds.contains(issue.statusId()));
            email.enqueue(issue, subscriptions);
            publishLogIfPending(issue);
            if (automation != null
                && reader instanceof ir.riton.radpa.integration.jira.AtlassianJiraReader jira)
              automation.onIntake(jira, issue);
          } catch (ResponseStatusException e) {
            failed = true;
            if (e.getStatusCode().equals(HttpStatus.SERVICE_UNAVAILABLE)) throw e;
            LOG.warn(
                "Jira intake could not read {} ({}); it will retry on a subsequent poll.",
                summary.key(),
                e.getStatusCode().value());
          } catch (org.springframework.web.client.RestClientException failure) {
            failed = true;
            LOG.warn("Jira intake operation did not complete; it will be retried on a later poll.");
          }
        }
        cursor = page.nextCursor();
      } while (cursor != null && visitedCursors.add(cursor));
      checkpoints.completed(ProcessingCheckpoints.Processor.JIRA_INTAKE, !failed);
      LOG.debug("Jira intake poll completed ({} issues seen).", seenKeys.size());
    } catch (ResponseStatusException e) {
      checkpoints.completed(ProcessingCheckpoints.Processor.JIRA_INTAKE, false);
      LOG.warn(
          "Jira intake polling paused ({}); it will retry on a subsequent poll.",
          e.getStatusCode().value());
    } catch (RuntimeException failure) {
      checkpoints.completed(ProcessingCheckpoints.Processor.JIRA_INTAKE, false);
      throw failure;
    }
  }

  private void publishLogIfPending(JiraIntakeReader.IntakeIssue issue) {
    if (!logAutomatic
        || issue.closed()
        || !("service_desk".equals(issue.projectType())
            || "software".equals(issue.projectType())
                && logComments.softwareIssue(issue.summary().key()))
        || !logComments.configuredFor(readerUrl)
        || !JiraInternalComment.hasCorrelationId(issue.description())
        || !service.jiraLogPending(issue.id())) return;
    try {
      var result = capture.capture(issue.summary().key(), issue.id());
      service.recordJiraLog(issue.id(), result.commentId());
    } catch (ResponseStatusException e) {
      LOG.warn(
          "Automatic log publication for {} could not be completed ({}).",
          issue.summary().key(),
          e.getStatusCode().value());
    }
  }
}
