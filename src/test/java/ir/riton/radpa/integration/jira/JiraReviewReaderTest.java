package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JiraReviewReaderTest {
  @ParameterizedTest
  @ValueSource(ints = {2,3})
  void searchesAcrossProjectsReadsLaterInternalCommentsAndPublishesAnInternalNoteOnce(int version) throws Exception {
    var sent = new CopyOnWriteArrayList<com.fasterxml.jackson.databind.JsonNode>();
    var searches = new CopyOnWriteArrayList<String>();
    var json = new ObjectMapper();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", exchange -> {
      try {
        var uri = exchange.getRequestURI();
        String body;
        if (uri.getPath().endsWith("/field")) {
          body = "[]";
        } else if (uri.getPath().endsWith("/search/jql") || uri.getPath().endsWith("/search")) {
          assertThat(exchange.getRequestMethod()).isEqualTo("POST");
          var request = json.readTree(exchange.getRequestBody());
          searches.add(request.path("jql").asText());
          assertThat(request.path("fields")).hasSize(2);
          assertThat(uri.getPath()).contains("/rest/api/"+version+"/search");
          body = "{\"issues\":[{\"key\":\"OTHER-2\"}]}";
        } else if (uri.getPath().endsWith("/issue/MAIN-1")) {
          body = """
              {"key":"MAIN-1","id":"10001","fields":{"summary":"Gateway timeout","description":"Fails when opening",
              "status":{"id":"1","name":"Open"},"project":{"projectTypeKey":"service_desk"}}}
              """;
        } else if ("POST".equals(exchange.getRequestMethod())) {
          var posted = json.readTree(exchange.getRequestBody());
          sent.add(posted);
          body = "{\"id\":\"33\",\"public\":false}";
        } else if (uri.getQuery().contains("start=0")) {
          body = """
              {"start":0,"isLastPage":false,"values":[{"body":"Customer description","public":true}]}
              """;
        } else {
          var values = new ArrayList<>(sent);
          values.addFirst(json.readTree("{\"body\":\"Internal resolution on the next page\",\"public\":false}"));
          body = json.writeValueAsString(java.util.Map.of("start", 1, "isLastPage", true, "values", values));
        }
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
      } finally {
        exchange.close();
      }
    });
    server.start();
    try {
      var origin = "http://127.0.0.1:" + server.getAddress().getPort();
      var reader = new AtlassianJiraReader(new JiraProperties("atlassian", origin,
          "", version, "project = MAIN", "none", "", ""));
      assertThat(reader.reviewCandidates("MAIN-1", List.of("Closed", "Customer Delivery"), List.of("timeout")))
          .containsExactly("OTHER-2");
      assertThat(searches).singleElement().asString().contains("status IN (\"Closed\", \"Customer Delivery\")",
          "key != \"MAIN-1\"").doesNotContain("project = MAIN");
      assertThat(reader.supportReviewCandidates("MAIN-1", List.of("Closed"), List.of("timeout")))
          .containsExactly("OTHER-2");
      assertThat(searches.getLast()).contains("issuetype = \"Support\"").doesNotContain("project = MAIN");
      assertThat(reader.reviewIssue("MAIN-1").comments())
          .containsExactly("Customer description", "Internal resolution on the next page");

      reader.publishReviewNote("MAIN-1", "[marker]", "Internal analysis");
      reader.publishReviewNote("MAIN-1", "[marker]", "Retried analysis");
      assertThat(sent).singleElement().satisfies(note -> {
        assertThat(note.path("public").isBoolean()).isTrue();
        assertThat(note.path("public").asBoolean()).isFalse();
        assertThat(note.path("body").asText()).isEqualTo("[marker]\nInternal analysis");
      });
    } finally {
      server.stop(0);
    }
  }
}
