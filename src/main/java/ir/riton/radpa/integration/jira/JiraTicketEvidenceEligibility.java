package ir.riton.radpa.integration.jira;

import ir.riton.radpa.application.evidence.EvidenceCapturePorts.EvidenceState;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Enforces the configured Jira status gate before publishing an evidence comment. */
@Component
public final class JiraTicketEvidenceEligibility implements EvidenceState {
  private final Set<String> eligibleStatuses;
  @org.springframework.beans.factory.annotation.Autowired private ir.riton.radpa.persistence.TicketRepository tickets;

  public JiraTicketEvidenceEligibility(
      @Value("${radpa.jira.evidence-eligible-statuses:Open,New,To Do}") String statuses) {
    eligibleStatuses = Arrays.stream(statuses.split(","))
        .map(String::strip).filter(value -> !value.isBlank())
        .map(value -> value.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
  }

  @Override
  public void requireBeforeHumanWork(String issueKey, String liveJiraStatus) {
    boolean owned = tickets != null && tickets.findAllByOrderByCreatedAtDesc().stream()
        .anyMatch(t -> issueKey.equals(t.key) && (t.humanStarted || "resolved".equals(t.phase)));
    if (owned || liveJiraStatus == null || !eligibleStatuses.contains(liveJiraStatus.strip().toLowerCase(Locale.ROOT))) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,
          "وضعیت فعلی Jira در فهرست مجاز پیش از شروع رسیدگی نیست؛ کامنت ثبت نشد.");
    }
  }

  @Override
  public void recordPublished(String issueKey, String commentId) {
    // Jira's internal comment marker is the durable idempotency record.
  }
}
