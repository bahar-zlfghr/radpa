package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import ir.riton.radpa.application.JiraCustomerMessages;
import ir.riton.radpa.application.JiraTicketReview;
import ir.riton.radpa.application.RadpaService;
import ir.riton.radpa.web.JiraReviewController;
import ir.riton.radpa.web.SessionController;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class JiraCustomerMessageFlowTest {
  @Test
  void analystApprovalSendsOnePublicMessageAndRetryOnlyChangesStatus(@TempDir Path temp) throws Exception {
    var json = new ObjectMapper();
    var comments = new CopyOnWriteArrayList<JsonNode>();
    var transitions = new AtomicInteger();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", exchange -> {
      try {
        String path = exchange.getRequestURI().getPath();
        boolean post = exchange.getRequestMethod().equals("POST");
        int code = 200;
        String body;
        if (path.equals("/rest/api/3/field")) {
          body = "[]";
        } else if (path.equals("/rest/api/3/issue/TEST-1/transitions") && post) {
          transitions.incrementAndGet();
          var transition = json.readTree(exchange.getRequestBody());
          if (!"71".equals(transition.at("/transition/id").asText())) code = 400;
          else code = transitions.get() == 1 ? 500 : 204;
          body = "{}";
        } else if (path.equals("/rest/api/3/issue/TEST-1/transitions")) {
          body = """
              {"transitions":[{"id":"71","to":{"id":"3","name":"Waiting for customer"}}]}
              """;
        } else if (path.equals("/rest/api/3/issue/TEST-1")) {
          body = """
              {"key":"TEST-1","id":"10001","fields":{"summary":"Sample ticket","description":"Example",
              "status":{"id":"1","name":"Open"},"project":{"projectTypeKey":"service_desk"}}}
              """;
        } else if (path.equals("/rest/servicedeskapi/request/TEST-1/comment") && post) {
          comments.add(json.readTree(exchange.getRequestBody()));
          code = 201;
          body = """
              {"id":"59","public":true}
              """;
        } else if (path.equals("/rest/servicedeskapi/request/TEST-1/comment")) {
          body = """
              {"start":0,"isLastPage":true,"values":[]}
              """;
        } else {
          code = 404;
          body = "{}";
        }
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, code == 204 ? -1 : response.length);
        if (code != 204) exchange.getResponseBody().write(response);
      } finally {
        exchange.close();
      }
    });
    server.start();
    try {
      var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("ticket.sqlite"));
      Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
      var deliveries = new JiraCustomerMessages(new JdbcTemplate(source), "Review", "Waiting for customer");
      new JdbcTemplate(source).update("INSERT INTO jira_customer_message_delivery "
          + "(issue_id,kind,reply_id,status,target_status,updated_at) VALUES ('10001','ACKNOWLEDGEMENT','','COMPLETE','Review',0)");
      var origin = "http://127.0.0.1:" + server.getAddress().getPort();
      var jira = new AtlassianJiraReader(new JiraProperties("atlassian", origin,
          "", 3, "project = TEST", "none", "", ""));
      var grant = new JiraReviewAuthorization.Grant("test", Instant.now().plusSeconds(120));
      var auth = mock(JiraReviewAuthorization.class);
      when(auth.configured()).thenReturn(true);
      when(auth.reader(grant)).thenReturn(jira);
      var tickets = mock(RadpaService.class);
      var reference = new RadpaService.JiraReference("TEST-1", "10001");
      when(tickets.jiraReference("case-1")).thenReturn(reference);
      var review = mock(JiraTicketReview.class);
      when(review.configured()).thenReturn(true);
      when(review.analyze(jira, reference)).thenReturn(new JiraTicketReview.Analysis(
          jira.reviewIssue("TEST-1").issue(), "خلاصه", "نسخهٔ برنامه چیست؟", List.of(), "revision"));
      when(tickets.groundedCustomerReview(eq("case-1"), any())).thenAnswer(call -> {
        JiraTicketReview.Analysis a = call.getArgument(1);
        return new JiraTicketReview.Analysis(a.source(), a.summary(), a.followUp(), a.similar(),
            a.revision(), false, JiraTicketReview.Readiness.INCOMPLETE);
      });
      var session = new MockHttpSession();
      session.setAttribute(SessionController.class.getName() + ".SIGNED_IN", true);
      session.setAttribute(SessionController.class.getName() + ".USERNAME", "analyst");
      session.setAttribute(JiraReviewController.class.getName() + ".access", grant);
      var mvc = MockMvcBuilders.standaloneSetup(new JiraReviewController(auth, review, tickets, deliveries, new ir.riton.radpa.web.JiraConnectedAccount(auth))).build();
      var base = "/api/tickets/case-1/jira-review";

      var result = mvc.perform(post(base).session(session).contentType("application/json").content("{\"version\":0}"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.customerMessage.status").value("DRAFT"))
          .andReturn();
      assertThat(comments).isEmpty();
      assertThat(transitions).hasValue(0);
      String token = json.readTree(result.getResponse().getContentAsByteArray()).at("/customerMessage/token").asText();
      var approval = json.writeValueAsString(Map.of("token", token, "body", "لطفاً نسخهٔ برنامه را بفرستید."));

      mvc.perform(post(base + "/customer-message").session(session).contentType("application/json").content(approval))
          .andExpect(status().isOk()).andExpect(jsonPath("$.message.status").value("SENT"));
      assertThat(comments).singleElement().satisfies(comment -> {
        assertThat(comment.path("public").asBoolean()).isTrue();
        assertThat(comment.path("body").asText()).isEqualTo("لطفاً نسخهٔ برنامه را بفرستید.");
      });
      assertThat(transitions).hasValue(1);
      mvc.perform(post(base + "/customer-message").session(session).contentType("application/json").content(approval))
          .andExpect(status().isOk()).andExpect(jsonPath("$.message.status").value("SENT"));
      assertThat(comments).hasSize(1);
      assertThat(transitions).hasValue(1);

      // Reopening the case in another application instance recovers the pending transition from the database.
      var reopened = MockMvcBuilders.standaloneSetup(new JiraReviewController(auth, review, tickets,
          new JiraCustomerMessages(new JdbcTemplate(source), "Review", "Waiting for customer"), new ir.riton.radpa.web.JiraConnectedAccount(auth))).build();
      reopened.perform(get(base + "/customer-message").session(session))
          .andExpect(status().isOk()).andExpect(jsonPath("$.message.status").value("SENT"));
      for (int attempt = 0; attempt < 2; attempt++) {
        reopened.perform(post(base + "/customer-message").session(session).contentType("application/json")
                .content("{\"retryTransition\":true}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.message.status").value("COMPLETE"));
      }
      assertThat(comments).hasSize(1);
      assertThat(transitions).hasValue(2);
    } finally {
      server.stop(0);
    }
  }
}
