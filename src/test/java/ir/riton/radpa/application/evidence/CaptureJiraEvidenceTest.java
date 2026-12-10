package ir.riton.radpa.application.evidence;

import static ir.riton.radpa.application.evidence.EvidenceCapturePorts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class CaptureJiraEvidenceTest {
  @Test
  void blocksACommentWhenLiveJiraStatusShowsHumanWorkHasStarted() {
    var searched = new AtomicBoolean();
    var written = new AtomicBoolean();
    JiraGateway jira = gateway(new JiraTicket("RADPA-123", "request-1", null, "billing", "test",
        Instant.parse("2026-01-01T00:00:00Z"), "In Progress"), written);
    var capture = new CaptureJiraEvidence(jira, criteria -> {
      searched.set(true);
      return new EvidenceSnapshot(java.util.List.of(new EvidenceItem("2026-01-01T00:00:00Z", "svc",
          "test", "error", "TimeoutException", "request timed out", "", "req-1", "", "", "", java.util.Map.of())),
          java.util.List.of(), java.util.List.of(),
          Instant.EPOCH, Instant.EPOCH, false);
    }, state((key, status) -> {
      if (!"Open".equals(status)) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }), 5, 28000);

    assertThatThrownBy(() -> capture.capture("RADPA-123"))
        .isInstanceOf(ResponseStatusException.class)
        .extracting(failure -> ((ResponseStatusException) failure).getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    assertThat(searched).isFalse();
    assertThat(written).isFalse();
  }

  @Test
  void rejectsUnidentifiedTicketWithoutServiceEnvironmentAndTime() {
    var searched = new AtomicBoolean();
    JiraGateway jira = gateway(new JiraTicket("RADPA-123", null, null, null, "test", null, "Open"),
        new AtomicBoolean());
    var capture = new CaptureJiraEvidence(jira, criteria -> {
      searched.set(true);
      return new EvidenceSnapshot(java.util.List.of(), java.util.List.of(), java.util.List.of(),
          Instant.EPOCH, Instant.EPOCH, true);
    }, state((key, status) -> {}), 5, 28000);

    assertThatThrownBy(() -> capture.capture("RADPA-123"))
        .isInstanceOf(ResponseStatusException.class)
        .extracting(failure -> ((ResponseStatusException) failure).getStatusCode())
        .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    assertThat(searched).isFalse();
  }

  private static JiraGateway gateway(JiraTicket ticket, AtomicBoolean written) {
    return new JiraGateway() {
      @Override public JiraTicket read(String issueKey) { return ticket; }
      @Override public Optional<PublishedComment> findExisting(String issueKey, String marker) {
        return Optional.empty();
      }
      @Override public PublishedComment addInternalEvidence(String issueKey, String serviceDeskId,
          String body, String filename, byte[] attachment) {
        written.set(true);
        return new PublishedComment("1", body, false);
      }
    };
  }

  private static EvidenceState state(java.util.function.BiConsumer<String, String> check) {
    return new EvidenceState() {
      @Override public void requireBeforeHumanWork(String key, String status) { check.accept(key, status); }
      @Override public void recordPublished(String key, String commentId) {}
    };
  }
}
