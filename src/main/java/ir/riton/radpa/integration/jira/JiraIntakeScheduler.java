package ir.riton.radpa.integration.jira;

import ir.riton.radpa.ai.OpenAiPreparedClient;
import ir.riton.radpa.domain.Ticket;
import java.time.Duration;
import java.util.ArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class JiraIntakeScheduler {
  private static final Logger log = LoggerFactory.getLogger(JiraIntakeScheduler.class);
  private static final long RETRY_DELAY_MS = Duration.ofMinutes(1).toMillis();
  private static final int AVAILABILITY_BATCH_SIZE = 50;
  private static final int DIRECT_LOOKUP_LIMIT = 5;
  private final JiraCloudClient jira;
  private final JiraIntakeStore store;
  private final JiraHistory history;
  private final OpenAiPreparedClient ai;
  private final boolean pollEnabled;
  private final boolean autoComment;
  private String nextPage;
  private String availabilityCursor = "";
  private long nextPollAt;
  private long nextModelAt;

  JiraIntakeScheduler(JiraCloudClient jira, JiraIntakeStore store, JiraHistory history,
      OpenAiPreparedClient ai, @Value("${radpa.jira.poll-enabled:true}") boolean pollEnabled,
      @Value("${radpa.jira.auto-comment:false}") boolean autoComment) {
    this.jira = jira;
    this.store = store;
    this.history = history;
    this.ai = ai;
    this.pollEnabled = pollEnabled;
    this.autoComment = autoComment;
  }

  @Scheduled(fixedDelayString = "${radpa.jira.poll-delay-ms:10000}",
      initialDelayString = "${radpa.jira.poll-delay-ms:10000}")
  void poll() {
    if (!pollEnabled || !jira.configured() || System.currentTimeMillis() < nextPollAt) return;
    try {
      var page = jira.readPage(nextPage);
      // Bring the whole page into the workspace before making any calls to the model.
      var imported = new ArrayList<Ticket>();
      for (var issue : page.issues()) imported.add(store.synchronizeIssue(issue));
      nextPage = page.nextPageToken();
      for (int i = 0; i < imported.size(); i++) {
        if (review(page.issues().get(i), imported.get(i))) break;
      }
      reconcileAvailability();
    } catch (ResponseStatusException e) {
      if (e.getStatusCode().value() != 429) nextPage = null;
      nextPollAt = System.currentTimeMillis() + RETRY_DELAY_MS;
      log.warn("Jira intake paused after an upstream response (HTTP {}).", e.getStatusCode().value());
    } catch (RuntimeException e) {
      nextPage = null;
      nextPollAt = System.currentTimeMillis() + RETRY_DELAY_MS;
      log.warn("Jira intake paused after a local failure ({}).", e.getClass().getSimpleName());
    }
  }

  private void reconcileAvailability() {
    var batch = store.availabilityBatch(availabilityCursor, AVAILABILITY_BATCH_SIZE);
    if (batch.isEmpty()) {
      availabilityCursor = "";
      return;
    }
    var readable = jira.readableIssueIds(batch.stream().map(row -> row.getIssueId()).toList());
    int directLookups = 0;
    for (var entry : batch) {
      String id = entry.getIssueId();
      if (readable.contains(id)) {
        if (entry.getUnavailable()) store.recordAvailability(id, false);
      } else if (!entry.getUnavailable()) {
        // A missing entry in a batch can also come from a partial response.
        if (directLookups == DIRECT_LOOKUP_LIMIT) return;
        directLookups++;
        if (!jira.issueIsReadable(id)) store.recordAvailability(id, true);
      }
      availabilityCursor = id;
    }
    if (batch.size() < AVAILABILITY_BATCH_SIZE) availabilityCursor = "";
  }

  private boolean review(JiraCloudClient.IntakeIssue issue, Ticket ticket) {
    if (!issue.canAutoComment() || !ai.jiraTriageConfigured()
        || System.currentTimeMillis() < nextModelAt) return false;
    String marker = issue.updated() + (autoComment ? ":history-publish" : ":history-preview");
    if (!JiraIntakeStore.available(ticket) || JiraIntakeStore.isOlder(ticket, issue)
        || marker.equals(ticket.jiraReviewedVersion)) return false;
    var context = history.context(issue);
    if (context.isEmpty()) {
      store.recordReview(issue.id(), marker, null);
      return false;
    }
    var result = ai.draftJiraReply(context.get());
    if (result.retryable()) {
      nextModelAt = System.currentTimeMillis() + RETRY_DELAY_MS;
      return true;
    }
    var reply = result.reply();
    if (!autoComment || reply == null) {
      store.recordReview(issue.id(), marker, reply);
      return true;
    }

    try {
      var previous = jira.findAutomationComment(issue.id());
      if (previous.isPresent()) {
        store.recordPublication(issue.id(), previous.get(), true);
        return true;
      }
      var fresh = jira.readIntakeIssue(issue.id()).filter(JiraCloudClient.IntakeIssue::canAutoComment)
          .filter(current -> current.updated().equals(issue.updated()) && current.labels().equals(issue.labels())
              && current.title().equals(issue.title()) && current.description().equals(issue.description()));
      if (fresh.isEmpty() || !store.claimPublication(issue.id(), reply)) return true;
      publish(fresh.get(), reply);
    } catch (ResponseStatusException e) {
      if (e.getStatusCode().value() == 404) {
        // An issue-level check distinguishes a missing issue from a missing comment endpoint.
        if (!jira.issueIsReadable(issue.id())) store.recordAvailability(issue.id(), true);
        return true;
      }
      throw e;
    }
    return true;
  }

  private void publish(JiraCloudClient.IntakeIssue issue, JiraReply reply) {
    try {
      store.recordPublication(issue.id(), jira.postAutomationComment(issue, reply), false);
    } catch (RuntimeException e) {
      // A network timeout can occur after Jira accepts the write. Do not send it again blindly.
      store.recordUncertainPublication(issue.id());
      throw e;
    }
  }

}
