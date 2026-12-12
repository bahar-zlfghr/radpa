package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.sun.net.httpserver.HttpServer;
import ir.riton.radpa.application.JiraEventProcessor;
import ir.riton.radpa.persistence.TicketRepository;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Isolated HTTP adapter + signed webhook + durable inbox + worker + real persistence. */
@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:sqlite::memory:",
      "radpa.jira.auth-mode=none",
      "radpa.jira.jql=project = TEST",
      "radpa.jira.webhook-enabled=true",
      "radpa.jira.webhook-secret=" + JiraWebhookWorkflowTest.SECRET,
      "radpa.jira.webhook-delay-ms=3600000",
      "radpa.jira.intake-enabled=false",
      "radpa.jira.automation-enabled=true",
      "radpa.jira.automation-username=publisher",
      "radpa.jira.support-status=Support",
      "radpa.auth.jira-publisher.password=fixture-password",
      "radpa.jira.intake-human-status-ids=human"
    })
@AutoConfigureMockMvc
@DirtiesContext
class JiraWebhookWorkflowTest {
  static final String SECRET = "isolated-webhook-fixture-secret-at-least-32";
  static final AtomicBoolean FAIL = new AtomicBoolean(true);
  static final CopyOnWriteArrayList<String> REQUESTS = new CopyOnWriteArrayList<>();
  static final HttpServer JIRA = startJira();
  @Autowired MockMvc mvc;
  @Autowired JiraEventProcessor worker;
  @Autowired ir.riton.radpa.application.JiraAutomation automation;
  @Autowired JdbcTemplate db;
  @Autowired TicketRepository tickets;

  @DynamicPropertySource
  static void origin(DynamicPropertyRegistry registry) {
    registry.add("radpa.jira.base-url", () -> "http://127.0.0.1:" + JIRA.getAddress().getPort());
  }

  @AfterAll
  static void stop() {
    JIRA.stop(0);
  }

  @Test
  void signedReplayAndConnectionFailureUseOneDurableEventAndTheFreshHumanStatus() throws Exception {
    assertThat(automation.enabled()).isTrue();
    byte[] body =
        """
{"webhookEvent":"jira:issue_updated","issue":{"key":"TEST-1","fields":{"status":{"id":"stale-new"}}}}
"""
            .getBytes(StandardCharsets.UTF_8);
    var mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    String signature = "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
    mvc.perform(post("/webhooks/jira").contentType("application/json").content(body))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            post("/webhooks/jira")
                .header("X-Hub-Signature", signature)
                .contentType("application/json")
                .content(body))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.newEvent").value(true));
    mvc.perform(
            post("/webhooks/jira")
                .header("X-Hub-Signature", signature)
                .contentType("application/json")
                .content(body))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.newEvent").value(false));
    assertThat(db.queryForObject("SELECT COUNT(*) FROM jira_event_inbox", Integer.class))
        .isEqualTo(1);
    worker.process();
    assertThat(db.queryForObject("SELECT state FROM jira_event_inbox", String.class))
        .isEqualTo("PENDING");
    assertThat(tickets.findByJiraIssueId("777")).isEmpty();
    FAIL.set(false);
    db.update("UPDATE jira_event_inbox SET available_at=0");
    worker.process();
    assertThat(db.queryForObject("SELECT state FROM jira_event_inbox", String.class))
        .isEqualTo("COMPLETE");
    var ticket = tickets.findByJiraIssueId("777").orElseThrow();
    assertThat(ticket.humanStarted).isTrue();
    assertThat(ticket.phase).isEqualTo("handling");
    long reads = REQUESTS.size();
    worker.process();
    assertThat(REQUESTS).hasSize((int) reads);
    assertThat(REQUESTS).allMatch(request -> request.startsWith("GET "));
  }

  private static HttpServer startJira() {
    try {
      var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext(
          "/",
          exchange -> {
            REQUESTS.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            try (exchange) {
              String path = exchange.getRequestURI().getPath();
              if (FAIL.get()) {
                exchange.sendResponseHeaders(503, -1);
                return;
              }
              String response =
                  switch (path) {
                    case "/rest/api/3/search/jql" -> "{\"issues\":[{\"key\":\"TEST-1\"}]}";
                    case "/rest/api/3/field" -> "[]";
                    case "/rest/api/3/issue/TEST-1/comment" -> "{\"comments\":[],\"total\":0}";
                    case "/rest/api/3/issue/TEST-1" ->
                        """
{"id":"777","key":"TEST-1","fields":{"summary":"Isolated workflow fixture","description":"Product: A",
"status":{"id":"human","name":"In progress","statusCategory":{"key":"indeterminate"}},
"project":{"projectTypeKey":"software"},"reporter":{"accountId":"fixture"}}}
""";
                    default -> null;
                  };
              if (response == null) {
                exchange.sendResponseHeaders(404, -1);
                return;
              }
              byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
              exchange.getResponseHeaders().set("Content-Type", "application/json");
              exchange.sendResponseHeaders(200, bytes.length);
              exchange.getResponseBody().write(bytes);
            }
          });
      server.start();
      return server;
    } catch (java.io.IOException failure) {
      throw new java.io.UncheckedIOException(failure);
    }
  }
}
