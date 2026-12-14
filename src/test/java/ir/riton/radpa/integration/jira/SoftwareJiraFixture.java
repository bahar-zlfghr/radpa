package ir.riton.radpa.integration.jira;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** A software-only Jira; any accidental JSM request fails. No live credentials or services. */
final class SoftwareJiraFixture implements AutoCloseable {
  final ObjectMapper json = new ObjectMapper();
  final List<JsonNode> comments = new CopyOnWriteArrayList<>();
  final List<String> requests = new CopyOnWriteArrayList<>();
  final AtomicBoolean failTransition = new AtomicBoolean();
  final AtomicBoolean ambiguousPost = new AtomicBoolean();
  final AtomicInteger postCount = new AtomicInteger();
  final AtomicInteger ids = new AtomicInteger(100);
  volatile String sender = "bot";
  volatile String status = "Open";
  volatile String projectType = "software";
  final HttpServer server;
  final int version;

  SoftwareJiraFixture(int version) throws IOException {
    this.version = version;
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", exchange -> {
      try (exchange) {
        String path = exchange.getRequestURI().getPath();
        String root = "/rest/api/" + version;
        String method = exchange.getRequestMethod();
        requests.add(method + " " + path);
        Object response;
        int code = 200;
        if (path.equals(root + "/field")) {
          response = List.of(Map.of("id", "customfield_10000", "name", "Product"));
        } else if (path.equals(root + "/issue/TEST-1")) {
          response = Map.of("id", "777", "key", "TEST-1", "fields", Map.ofEntries(
              Map.entry("summary", "خطا هنگام ثبت پیش‌نویس بیمه‌نامه"),
              Map.entry("description", "در مرحله ثبت پیش‌نویس صدور بیمه‌نامه با خطا مواجه می‌شوم.\nProduct: صدور"),
              Map.entry("customfield_10000", "صدور"),
              Map.entry("created", "2026-12-14T08:00:00Z"),
              Map.entry("status", Map.of("id", status, "name", status,
                  "statusCategory", Map.of("key", status.equals("Closed") ? "done" : "new"))),
              Map.entry("priority", Map.of("name", "Medium")),
              Map.entry("project", Map.of("projectTypeKey", projectType, "key", "TEST")),
              Map.entry("issuetype", Map.of("name", "Bug")),
              Map.entry("reporter", Map.of("accountId", "customer", "key", "customer"))));
        } else if (path.equals(root + "/issue/TEST-1/transitions")) {
          if (method.equals("POST")) {
            var body = json.readTree(exchange.getRequestBody());
            if (failTransition.getAndSet(false)) code = 500;
            else {status = body.at("/transition/id").asText(); code = 204;}
            response = Map.of();
          } else response = Map.of("transitions", List.of("Review", "Waiting", "Support").stream()
              .map(s -> Map.of("id", s, "to", Map.of("id", s, "name", s))).toList());
        } else if (path.equals(root + "/issue/TEST-1/comment")) {
          if (method.equals("POST")) {
            postCount.incrementAndGet();
            var comment = (ObjectNode) json.readTree(exchange.getRequestBody());
            comment.put("id", String.valueOf(ids.incrementAndGet()));
            comment.set("author", json.valueToTree(Map.of("accountId", sender, "key", sender)));
            comment.put("created", Instant.now().toString());
            comments.add(comment); response = comment;
            code = ambiguousPost.getAndSet(false) ? 500 : 201;
          } else response = Map.of("startAt", 0, "total", comments.size(), "comments", comments);
        } else if (path.startsWith(root + "/issue/TEST-1/comment/")) {
          var id = path.substring(path.lastIndexOf('/') + 1);
          var found = comments.stream().filter(c -> id.equals(c.path("id").asText())).findFirst();
          response = found.isPresent() ? found.get() : Map.of();
          if (found.isEmpty()) code = 404;
        } else {code = 404; response = Map.of("error", "Unexpected endpoint");}
        var bytes = json.writeValueAsBytes(response);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(code, code == 204 ? -1 : bytes.length);
        if (code != 204) exchange.getResponseBody().write(bytes);
      }
    });
    server.start();
  }

  String baseUrl() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

  AtlassianJiraReader reader() {
    return new AtlassianJiraReader(new JiraProperties("atlassian", baseUrl(), "", version,
        "project = TEST", "none", "", ""));
  }

  void reply(String text, String author, boolean restricted) {
    var node = json.createObjectNode();
    node.put("id", String.valueOf(ids.incrementAndGet()));
    node.set("body", json.valueToTree(JiraRichText.body(text, version)));
    node.set("author", json.valueToTree(Map.of("accountId", author, "key", author)));
    node.put("created", Instant.now().toString());
    if (restricted) node.set("visibility", json.valueToTree(Map.of("type", "role", "value", "Support")));
    comments.add(node);
  }

  @Override public void close() { server.stop(0); }
}
