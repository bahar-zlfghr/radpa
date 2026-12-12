package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.sun.net.httpserver.HttpServer;
import ir.riton.radpa.application.evidence.CaptureJiraEvidence;
import ir.riton.radpa.application.JiraIntakeScheduler;
import ir.riton.radpa.application.JiraEmailNotifications;
import ir.riton.radpa.application.RadpaService;
import ir.riton.radpa.integration.elastic.ErrorLogSearch;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class JiraInternalCommentTest {
  @Test
  void findsExactErrorsPostsAnInternalCommentAndDoesNotDuplicateIt() throws Exception {
    var posted = new AtomicBoolean();
    var posts = new AtomicInteger();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", exchange -> {
      String path = exchange.getRequestURI().getPath();
      String method = exchange.getRequestMethod();
      String response;
      if (path.equals("/rest/servicedeskapi/request/RADPA-123") && method.equals("GET")) {
        response = """
            {"issueKey":"RADPA-123","issueId":"10001","requestFieldValues":[{"fieldId":"description","value":"شرح مشکل\\nRequest ID: radpa-demo-42\\nاطلاعات بیشتر"}]}
            """;
      } else if (path.equals("/rest/servicedeskapi/request/RADPA-123/comment") && method.equals("GET")) {
        response = posted.get()
            ? """
                {"isLastPage":true,"values":[{"id":"991","public":false,"body":"ردپا | گزارش خطا | Request ID: radpa-demo-42\\n2026-01-01T00:00:00Z | invoice | SQLIntegrityConstraintViolationException | شمارهٔ فاکتور تکراری"}]}
                """
            : "{\"isLastPage\":true,\"values\":[]}";
      } else if (path.equals("/radpa-demo-error-logs/_search")) {
        response = """
            {"timed_out":false,"hits":{"hits":[{"_source":{"@timestamp":"2026-01-01T00:00:00Z","service":{"name":"invoice"},"error":{"type":"SQLIntegrityConstraintViolationException","summary":"شمارهٔ فاکتور تکراری"}}}]}}
            """;
      } else if (path.equals("/rest/servicedeskapi/request/RADPA-123/comment") && method.equals("POST")) {
        posts.incrementAndGet();
        String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(requestBody).contains("\"public\":false", "Request ID: radpa-demo-42", "شمارهٔ فاکتور تکراری");
        posted.set(true);
        response = """
            {"id":"991","public":false,"body":"ردپا | گزارش خطا | Request ID: radpa-demo-42\\n2026-01-01T00:00:00Z | invoice | SQLIntegrityConstraintViolationException | شمارهٔ فاکتور تکراری"}
            """;
      } else {
        exchange.sendResponseHeaders(404, -1);
        exchange.close();
        return;
      }
      byte[] body = response.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    server.start();
    try {
      String base = "http://127.0.0.1:" + server.getAddress().getPort();
      var logs = new ErrorLogSearch(base, "radpa-demo-error-logs");
      var comments = new JiraInternalComment(base, "agent@example.test", "test-token", logs);

      assertThat(comments.configuredFor(base + "/")).isTrue();
      assertThat(comments.configuredFor("https://another.example.test")).isFalse();
      assertThatThrownBy(() -> comments.publish("RADPA-123", "99999"))
          .isInstanceOf(ResponseStatusException.class);
      assertThat(posts).hasValue(0);
      var created = comments.publish("RADPA-123", "10001");
      var duplicate = comments.publish("RADPA-123", "10001");

      assertThat(created.alreadyPosted()).isFalse();
      assertThat(created.commentId()).isEqualTo("991");
      assertThat(created.comment()).contains("شمارهٔ فاکتور تکراری");
      assertThat(duplicate.alreadyPosted()).isTrue();
      assertThat(duplicate.commentId()).isEqualTo(created.commentId());
      assertThat(posts).hasValue(1);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void onlyAutomaticModePublishesAnEligibleIntakeAndSkipsTheNextPoll() {
    var service = mock(RadpaService.class);
    var reader = mock(JiraIntakeReader.class);
    var comments = mock(JiraInternalComment.class);
    var summary = new JiraReader.Summary("RADPA-123", "Ticket", "To Do");
    var base = "https://jira.example.test";
    var issue = new JiraIntakeReader.IntakeIssue("10001", summary,
        "Trace ID: 00000000000000000000000000000042",
        "10003", false, List.of(), URI.create(base + "/browse/RADPA-123"), "service_desk");
    var capture = mock(CaptureJiraEvidence.class);
    var email = mock(JiraEmailNotifications.class);
    when(reader.provider()).thenReturn("atlassian");
    when(reader.configured()).thenReturn(true);
    when(reader.list(null)).thenReturn(new JiraReader.Page(List.of(summary), null));
    when(reader.readForIntake(summary.key(), true)).thenReturn(issue);
    when(comments.configuredFor(base)).thenReturn(true);
    when(capture.capture(summary.key(), issue.id())).thenReturn(
        new CaptureJiraEvidence.CaptureResult(summary.key(), null,
            "00000000000000000000000000000042", "991", "Evidence", false));
    when(service.jiraLogPending(issue.id())).thenReturn(true, false);

    var manual = new JiraIntakeScheduler(List.of(reader),service,comments,capture,email,
        ir.riton.radpa.JiraSettingsFixtures.bind(java.util.Map.of("base-url",base,"auth-mode","basic","username","fixture","token","synthetic","jql","project = TEST","intake-enabled",true)),mock(ir.riton.radpa.application.ProcessingCheckpoints.class));
    manual.ready();
    manual.poll();
    verify(capture, never()).capture(summary.key(), issue.id());

    var automatic = new JiraIntakeScheduler(List.of(reader),service,comments,capture,email,
        ir.riton.radpa.JiraSettingsFixtures.bind(java.util.Map.of("base-url",base,"auth-mode","basic","username","fixture","token","synthetic","jql","project = TEST","intake-enabled",true,"log-automatic",true)),mock(ir.riton.radpa.application.ProcessingCheckpoints.class));
    automatic.ready();
    automatic.poll();
    automatic.poll();
    verify(capture, times(1)).capture(summary.key(), issue.id());
    verify(service).recordJiraLog(issue.id(), "991");
  }
}
