package ir.riton.radpa.application.evidence;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;

public final class EvidenceCapturePorts {
  private EvidenceCapturePorts() {}

  public interface JiraGateway {
    JiraTicket read(String issueKey);
    default JiraTicket read(String issueKey, String expectedIssueId) {
      return read(issueKey);
    }
    Optional<PublishedComment> findExisting(String issueKey, String marker);
    PublishedComment addInternalEvidence(String issueKey, String serviceDeskId, String comment,
        String filename, byte[] attachment);
  }

  public interface EvidenceSource {
    EvidenceSnapshot search(EvidenceCriteria criteria);
  }

  public interface TicketEligibility {
    void requireBeforeHumanWork(String issueKey, String liveJiraStatus);
  }

  public interface EvidenceState extends TicketEligibility {
    void recordPublished(String issueKey, String commentId);
  }

  public record JiraTicket(
      String issueKey,
      String requestId,
      String traceId,
      String service,
      String environment,
      Instant occurredAt,
      String jiraStatus,
      String serviceDeskId,
      String description) {
    public JiraTicket(String issueKey, String requestId, String traceId, String service,
        String environment, Instant occurredAt, String jiraStatus, String serviceDeskId) {
      this(issueKey, requestId, traceId, service, environment, occurredAt, jiraStatus, serviceDeskId, "");
    }
    public JiraTicket(String issueKey, String requestId, String traceId, String service,
        String environment, Instant occurredAt, String jiraStatus) {
      this(issueKey, requestId, traceId, service, environment, occurredAt, jiraStatus, null, "");
    }
    public String marker() {
      String correlation = requestId != null ? "request:" + requestId
          : traceId != null ? "trace:" + traceId
          : "fallback:" + service + ":" + environment + ":" + occurredAt;
      return "ردپا | شواهد رخداد | " + issueKey + " | " + correlation;
    }
  }

  public record EvidenceCriteria(
      String requestId,
      String traceId,
      String service,
      String environment,
      Instant occurredAt,
      long windowMinutes) {
    public boolean hasCorrelationId() {
      return requestId != null || traceId != null;
    }
  }

  public record EvidenceSnapshot(
      List<EvidenceItem> logs,
      List<EvidenceItem> traces,
      List<EvidenceItem> metrics,
      Instant from,
      Instant to,
      boolean fallbackMatch) {
    public EvidenceSnapshot {
      logs = List.copyOf(logs);
      traces = List.copyOf(traces);
      metrics = List.copyOf(metrics);
    }
  }

  public record EvidenceItem(
      String timestamp,
      String service,
      String environment,
      String level,
      String errorType,
      String message,
      String stackTrace,
      String correlationId,
      String operation,
      String durationMicros,
      String outcome,
      Map<String, String> metrics,
      String rawDocument) {
    public EvidenceItem(String timestamp, String service, String environment, String level,
        String errorType, String message, String stackTrace, String correlationId,
        String operation, String durationMicros, String outcome, Map<String, String> metrics) {
      this(timestamp, service, environment, level, errorType, message, stackTrace,
          correlationId, operation, durationMicros, outcome, metrics, "{}");
    }
    public EvidenceItem {
      metrics = Collections.unmodifiableMap(new LinkedHashMap<>(metrics));
    }
  }

  public record PublishedComment(String id, String body, boolean alreadyPosted) {}
}
