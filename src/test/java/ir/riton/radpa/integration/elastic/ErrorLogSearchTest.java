package ir.riton.radpa.integration.elastic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import ir.riton.radpa.application.evidence.EvidenceCapturePorts.EvidenceCriteria;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class ErrorLogSearchTest {
  @Test
  void searchesAllRetainedEventsForCorrelationIdEvenWhenTicketTimeIsLater() throws Exception {
    var requestBody = new AtomicReference<String>();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/logs/_search", exchange -> {
      requestBody.set(new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
      byte[] body = """
          {"timed_out":false,"_shards":{"failed":0},"hits":{"total":{"value":1},"hits":[
            {"_source":{"@timestamp":"2026-01-01T00:00:00Z","requestID":"request-1","error":{"summary":"failure"}}}
          ]}}
          """.getBytes(java.nio.charset.StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    server.start();
    try {
      var source = new ErrorLogSearch("http://127.0.0.1:" + server.getAddress().getPort(),
          "", "logs", "", "");
      var criteria = new EvidenceCriteria("request-1", null, null, null,
          Instant.parse("2026-01-03T00:00:00Z"), 5);

      var snapshot = source.search(criteria);

      assertThat(snapshot.logs()).hasSize(1);
      assertThat(requestBody.get()).contains("request-1").doesNotContain("\"range\"");
      assertThat(snapshot.from()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
      assertThat(snapshot.to()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void redactsEmailAndTokenValuesInsideArrayFieldsInEvidenceAttachment() throws Exception {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/logs/_search", exchange -> {
      exchange.getRequestBody().readAllBytes();
      byte[] body = """
          {"timed_out":false,"_shards":{"failed":0},"hits":{"total":{"value":1},"hits":[
            {"_source":{"@timestamp":"2026-01-01T00:00:00Z","requestID":"request-1","context":["person@example.com","token=secret-value"]}}
          ]}}
          """.getBytes(java.nio.charset.StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    server.start();
    try {
      var source = new ErrorLogSearch("http://127.0.0.1:" + server.getAddress().getPort(),
          "", "logs", "", "");

      var snapshot = source.search(new EvidenceCriteria("request-1", null, null, null, null, 5));

      assertThat(snapshot.logs().getFirst().rawDocument())
          .contains("[EMAIL]")
          .contains("token=[REDACTED]")
          .doesNotContain("person@example.com", "secret-value");
    } finally {
      server.stop(0);
    }
  }

  @Test
  void refusesAmbiguousServiceTimeFallbackInsteadOfChoosingAnUnrelatedTransaction() throws Exception {
    var traceQueries = new AtomicInteger();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/logs/_search", exchange -> {
      exchange.getRequestBody().readAllBytes();
      byte[] body = """
          {"timed_out":false,"hits":{"total":{"value":2},"hits":[
            {"_source":{"trace":{"id":"trace-one"},"error":{"summary":"first"}}},
            {"_source":{"trace":{"id":"trace-two"},"error":{"summary":"second"}}}
          ]}}
          """.getBytes(java.nio.charset.StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    server.createContext("/traces/_search", exchange -> {
      traceQueries.incrementAndGet();
      exchange.sendResponseHeaders(500, -1);
      exchange.close();
    });
    server.start();
    try {
      var source = new ErrorLogSearch("http://127.0.0.1:" + server.getAddress().getPort(),
          "", "logs", "traces", "");
      var criteria = new EvidenceCriteria(null, null, "invoice", "test",
          Instant.parse("2026-01-01T00:00:00Z"), 5);

      assertThatThrownBy(() -> source.search(criteria))
          .isInstanceOf(ResponseStatusException.class)
          .extracting(failure -> ((ResponseStatusException) failure).getStatusCode())
          .isEqualTo(HttpStatus.CONFLICT);
      assertThat(traceQueries).hasValue(0);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void readsElasticApmMetricsetSamplesWhenBuildingEvidenceMetrics() throws Exception {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/logs/_search", exchange -> respond(exchange, """
        {"timed_out":false,"_shards":{"failed":0},"hits":{"total":{"value":1},"hits":[
          {"_source":{"@timestamp":"2026-01-01T00:00:00Z","request":{"id":"request-1"},
            "service":{"name":"invoice","environment":"demo"}}}
        ]}}
        """));
    server.createContext("/traces/_search", exchange -> respond(exchange, emptySearch()));
    server.createContext("/metrics/_search", exchange -> respond(exchange, """
        {"timed_out":false,"_shards":{"failed":0},"hits":{"total":{"value":1},"hits":[
          {"_source":{"@timestamp":"2026-01-01T00:00:00Z","service":{"name":"invoice","environment":"demo"},
            "metricset":{"samples":{"system.cpu.total.pct":{"value":0.91},
              "system":{"memory":{"actual":{"used":{"bytes":{"value":1503238553}}}}},
              "jvm.memory.heap.used":{"value":1610612736}}}}}
        ]}}
        """));
    server.start();
    try {
      var source = new ErrorLogSearch("http://127.0.0.1:" + server.getAddress().getPort(),
          "", "logs", "traces", "metrics");

      var snapshot = source.search(new EvidenceCriteria("request-1", null, null, null, null, 5));

      assertThat(snapshot.metrics()).hasSize(1);
      assertThat(snapshot.metrics().getFirst().metrics())
          .containsEntry("cpu", "0.91")
          .containsEntry("memoryBytes", "1503238553")
          .containsEntry("heapUsed", "1610612736");
    } finally {
      server.stop(0);
    }
  }

  private static String emptySearch() {
    return """
        {"timed_out":false,"_shards":{"failed":0},"hits":{"total":{"value":0},"hits":[]}}
        """;
  }

  private static void respond(com.sun.net.httpserver.HttpExchange exchange, String json)
      throws java.io.IOException {
    exchange.getRequestBody().readAllBytes();
    byte[] body = json.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(200, body.length);
    exchange.getResponseBody().write(body);
    exchange.close();
  }
}
