package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import ir.riton.radpa.application.JiraIntakeScheduler;
import ir.riton.radpa.domain.Knowledge;
import ir.riton.radpa.domain.Ticket;
import ir.riton.radpa.persistence.KnowledgeRepository;
import ir.riton.radpa.persistence.TicketRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:sqlite::memory:",
    "radpa.auth.jira-publisher.password=fixture-password",
    "radpa.jira.jql=project = DEMO ORDER BY updated DESC",
    "radpa.jira.auth-mode=none",
    "radpa.jira.intake-enabled=true",
    "radpa.jira.intake-delay-ms=3600000",
    "radpa.scheduler-delay-ms=3600000"
})
@AutoConfigureMockMvc
class JiraReadIntegrationTest {
  private static final String SUMMARY = """
      {"key":"DEMO-42","fields":{"summary":"Synthetic Jira issue","status":{"name":"Open"}}}
      """;
  private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();
  private static final HttpServer JIRA = startJira();
  private static final String API = "/api/integrations/jira";
  private static final AtomicBoolean INTAKE_SCENARIO = new AtomicBoolean();
  private static final AtomicBoolean CUSTOMER_REPLIED = new AtomicBoolean();

  @Autowired MockMvc mvc;
  @Autowired TicketRepository tickets;
  @Autowired KnowledgeRepository knowledge;
  @Autowired JiraIntakeScheduler intake;

  @DynamicPropertySource
  static void connection(DynamicPropertyRegistry registry) {
    registry.add("radpa.jira.base-url", () -> origin() + "/cloud");
    registry.add("radpa.jira.browse-url", () -> "https://jira.example.test/support");
  }

  @AfterAll
  static void stopJira() {
    JIRA.stop(0);
  }

  @Test
  void authenticatedPreviewReadsJiraLiveWithoutPersistingItsContents() throws Exception {
    long ticketCount = tickets.count();
    long knowledgeCount = knowledge.count();
    mvc.perform(get(API + "/issues")).andExpect(status().isUnauthorized());
    var session = publisherSession();

    mvc.perform(get(API + "/issues").session(session))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.issues[0].key").value("DEMO-42"))
        .andExpect(jsonPath("$.nextCursor").value("x+y/z"));
    mvc.perform(get(API + "/issues").param("cursor", "x+y/z").session(session))
        .andExpect(status().isOk());
    mvc.perform(get(API + "/issues/DEMO-42").session(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.description").value("First line\nSecond line"))
        .andExpect(jsonPath("$.comments[0].body").value("Synthetic <comment>"))
        .andExpect(jsonPath("$.comments[0].author").value("Test Analyst"))
        .andExpect(jsonPath("$.totalComments").value(25))
        .andExpect(jsonPath("$.browseUrl").value("https://jira.example.test/support/browse/DEMO-42"));
    mvc.perform(get(API + "/issues/DEMO-43").session(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.commentsAvailable").value(false))
        .andExpect(jsonPath("$.browseUrl").value("https://jira.example.test/support/browse/DEMO-43"));
    mvc.perform(get(API + "/issues/DEMO-404").session(session)).andExpect(status().isNotFound());
    mvc.perform(post(API + "/issues/DEMO-42").session(session).header("X-Radpa-Client", "mvp"))
        .andExpect(status().isForbidden());

    assertThat(REQUESTS).anyMatch(request -> request.startsWith("GET /cloud/rest/api/3/search/jql?")
        && request.contains("jql=project%20%3D%20DEMO") && request.contains("nextPageToken=x%2By%2Fz"));
    assertThat(REQUESTS).allMatch(request -> request.startsWith("GET "));
    assertThat(tickets.count()).isEqualTo(ticketCount);
    assertThat(knowledge.count()).isEqualTo(knowledgeCount);
    assertThat(tickets.findAll()).noneMatch(ticket -> "DEMO-42".equals(ticket.key));
  }

  @Test
  void dataCenterUsesContextPathOffsetPagingAndPlainText() {
    var reader = new AtlassianJiraReader(new JiraProperties("atlassian", origin() + "/dc/",
        "", 2, "project = DEMO", "none", "", ""));
    assertThat(reader.list(null).nextCursor()).isEqualTo("1");
    assertThat(reader.list("1").nextCursor()).isNull();
    var issue = reader.read("DEMO-42");
    assertThat(issue.description()).isEqualTo("Data Center description");
    assertThat(issue.comments()).extracting(JiraReader.Comment::body).containsExactly("Plain comment");
    assertThat(issue.browseUrl().toString()).isEqualTo(origin() + "/dc/browse/DEMO-42");
  }

  @Test
  void repeatedIntakeKeepsWorkflowAndReadsSourceTextOnDemand() throws Exception {
    var pattern = new Knowledge();
    pattern.id = "jira-intake-fixture";
    pattern.title = "خطای ذخیره پرونده آزمایشی";
    pattern.problem = pattern.title;
    pattern.module = "صدور";
    pattern.sourceQuote = "پشتیبان برای بررسی، نام کاربری و نمونه رخداد را درخواست کرد.";
    pattern.requirements = List.of("username", "sample");
    pattern.matchTerms = List.of("ذخیره پرونده آزمایشی");
    pattern.verified = true;
    knowledge.save(pattern);
    INTAKE_SCENARIO.set(true);
    try {
      intake.poll();
      var waiting = intakeTicket();
      assertThat(waiting.phase).isEqualTo("waiting");
      assertThat(waiting.comments).singleElement().satisfies(comment -> assertThat(comment.kind()).isEqualTo("bot"));

      CUSTOMER_REPLIED.set(true);
      intake.poll();
      var completed = intakeTicket();
      assertThat(completed.id).isEqualTo(waiting.id);
      assertThat(completed.phase).isEqualTo("ready");
      assertThat(completed.fields).containsEntry("username", "radpa-demo-user").containsEntry("sample", "RADPA-SAMPLE-001");
      assertThat(completed.title).isEqualTo("RADPA-9");
      assertThat(completed.description).isEmpty();
      assertThat(completed.comments).singleElement().satisfies(comment -> assertThat(comment.kind()).isEqualTo("bot"));
      assertThat(completed.jiraReplyIds).containsExactly("10004");

      mvc.perform(get("/api/tickets/" + completed.id + "/jira").session(publisherSession()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.summary.title").value(pattern.title))
          .andExpect(jsonPath("$.description").value(pattern.title + "\nProduct: صدور"))
          .andExpect(jsonPath("$.replies[0].id").value("10004"))
          .andExpect(jsonPath("$.replies[0].body").value("نام کاربری: radpa-demo-user\nنمونه رخداد: RADPA-SAMPLE-001"));

      intake.poll();
      var repeated = intakeTicket();
      assertThat(repeated.version).isEqualTo(completed.version);
      assertThat(repeated.comments).isEqualTo(completed.comments);
      assertThat(repeated.jiraReplyIds).isEqualTo(completed.jiraReplyIds);
      assertThat(repeated.events).isEqualTo(completed.events);
      assertThat(REQUESTS).anyMatch(request -> request.contains("RADPA-9/comment?startAt=3"));
      assertThat(REQUESTS).allMatch(request -> request.startsWith("GET "));
    } finally {
      INTAKE_SCENARIO.set(false);
    }
  }

  private MockHttpSession publisherSession() throws Exception {
    return (MockHttpSession) mvc.perform(post("/api/session/login")
        .header("X-Radpa-Client", "mvp").contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"username":"publisher","password":"fixture-password"}
            """)).andExpect(status().isOk()).andReturn().getRequest().getSession(false);
  }

  private Ticket intakeTicket() {
    var imported = tickets.findAll().stream().filter(ticket -> ticket.key.equals("RADPA-9")).toList();
    assertThat(imported).hasSize(1);
    return imported.getFirst();
  }

  private static String origin() {
    return "http://127.0.0.1:" + JIRA.getAddress().getPort();
  }

  private static HttpServer startJira() {
    try {
      var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext("/", JiraReadIntegrationTest::respond);
      server.start();
      return server;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void respond(HttpExchange exchange) throws IOException {
    var uri = exchange.getRequestURI();
    REQUESTS.add(exchange.getRequestMethod() + " " + uri);
    String body = switch (uri.getPath()) {
      case "/cloud/rest/api/3/search/jql" -> INTAKE_SCENARIO.get()
          ? "{\"issues\":[" + SUMMARY.replace("DEMO-42", "RADPA-9") + "]}"
          : "{\"issues\":[" + SUMMARY + "],\"nextPageToken\":\"x+y/z\"}";
      case "/dc/rest/api/2/search" -> uri.getQuery().contains("startAt=1")
          ? "{\"issues\":[" + SUMMARY.replace("DEMO-42", "DEMO-43") + "],\"total\":2}"
          : "{\"issues\":[" + SUMMARY + "],\"total\":2}";
      case "/cloud/rest/api/3/issue/DEMO-42" -> """
          {"key":"DEMO-42","fields":{"summary":"Synthetic Jira issue","status":{"name":"Open"},"description":
          {"type":"doc","content":[{"type":"paragraph","content":[{"type":"text","text":"First line"}]},
          {"type":"paragraph","content":[{"type":"text","text":"Second line"}]}]}}}
          """;
      case "/cloud/rest/api/3/issue/DEMO-43" -> SUMMARY.replace("DEMO-42", "DEMO-43");
      case "/cloud/rest/api/3/issue/DEMO-42/comment" -> """
          {"total":25,"comments":[{"author":{"displayName":"Test Analyst"},"created":"2026-01-01T10:00:00Z",
          "body":{"type":"doc","content":[{"type":"paragraph","content":[{"type":"text","text":"Synthetic <comment>"}]}]}}]}
          """;
      case "/cloud/rest/api/3/issue/RADPA-9" -> """
          {"id":"10011","key":"RADPA-9","fields":{"summary":"خطای ذخیره پرونده آزمایشی",
            "status":{"id":"10003","name":"To Do","statusCategory":{"key":"new"}},
            "description":"خطای ذخیره پرونده آزمایشی\\nProduct: صدور",
            "reporter":{"accountId":"fixture-customer"},"project":{"projectTypeKey":"software"}}}
          """;
      case "/cloud/rest/api/3/issue/RADPA-9/comment" -> uri.getQuery().contains("startAt=3")
          ? """
              {"startAt":3,"total":4,"comments":[{"id":"10004","created":"2026-12-09T21:46:07.902+0330",
                "author":{"accountId":"fixture-customer","displayName":"Fixture Customer"},
                "body":{"type":"doc","content":[
                  {"type":"paragraph","content":[{"type":"text","text":"نام کاربری: radpa-demo-user"}]},
                  {"type":"paragraph","content":[{"type":"text","text":"نمونه رخداد: RADPA-SAMPLE-001"}]}
                ]}}]}
              """
          : """
              {"startAt":0,"total":%d,"comments":[
                {"id":"1","author":{"accountId":"different-user"},"body":"نام کاربری: another-user"},
                {"id":"2","author":{"accountId":"fixture-customer"},"jsdPublic":false,"body":"نام کاربری: private"},
                {"id":"3","author":{"accountId":"fixture-customer"},"visibility":{"type":"role"},"body":"نام کاربری: restricted"}
              ]}
              """.formatted(CUSTOMER_REPLIED.get() ? 4 : 3);
      case "/dc/rest/api/2/issue/DEMO-42" -> """
          {"key":"DEMO-42","fields":{"summary":"Synthetic Jira issue","description":"Data Center description"}}
          """;
      case "/dc/rest/api/2/issue/DEMO-42/comment" -> """
          {"total":1,"comments":[{"body":"Plain comment"}]}
          """;
      default -> null;
    };
    try (exchange) {
      if (body == null) {
        exchange.sendResponseHeaders(404, -1);
        return;
      }
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, bytes.length);
      exchange.getResponseBody().write(bytes);
    }
  }
}
