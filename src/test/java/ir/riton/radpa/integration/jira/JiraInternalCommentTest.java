package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import ir.riton.radpa.integration.elastic.ErrorLogSearch;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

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
            {"issueKey":"RADPA-123","requestFieldValues":[{"fieldId":"description","value":"شرح مشکل\\nRequest ID: radpa-demo-42\\nاطلاعات بیشتر"}]}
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

      var created = comments.publish("RADPA-123");
      var duplicate = comments.publish("RADPA-123");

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
}
