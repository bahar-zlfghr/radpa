package ir.riton.radpa.integration.jira;

import static ir.riton.radpa.integration.jira.JiraResponses.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.stream.StreamSupport;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.server.ResponseStatusException;

/** Task creation and issue links; ownership guards are supplied by the session-specific adapter. */
final class JiraIssueOperations {
  private final JiraHttpTransport http;
  private final BiConsumer<String, String> requireWritable;

  JiraIssueOperations(JiraHttpTransport http, BiConsumer<String, String> requireWritable) {
    this.http = http;
    this.requireWritable = requireWritable;
  }

  public String findIssueByLabel(String project, String label) {
    String jql = "project = " + jqlLiteral(project) + " AND labels = " + jqlLiteral(label);
    var query = http.endpoint("search");
    if (http.apiVersion() == 3) query.pathSegment("jql");
    var page =
        http.get(
            query
                .queryParam("jql", "{jql}")
                .queryParam("fields", "summary")
                .queryParam("maxResults", 2)
                .encode()
                .buildAndExpand(jql)
                .toUri());
    var issues = array(page, "issues");
    if (issues.size() > 1)
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "چند تسک برای یک پیشنهاد پیدا شد؛ بررسی انسانی لازم است.");
    return issues.isEmpty() ? null : issues.get(0).path("key").asText();
  }

  public String createImprovement(
      String project, String type, String product, List<String> keys, String label) {
    if (!project.matches("[A-Z][A-Z0-9_]{0,62}") || type.isBlank() || type.length() > 80)
      throw new IllegalArgumentException("پروژه یا نوع تسک معتبر نیست.");
    String description =
        "پیشنهاد بررسی گزارش‌های پرتکرار؛ علت مشترک قطعی اعلام نشده است.\nمنابع: "
            + String.join("، ", keys);
    Object body =
        http.apiVersion() == 3
            ? Map.of(
                "type",
                "doc",
                "version",
                1,
                "content",
                List.of(
                    Map.of(
                        "type",
                        "paragraph",
                        "content",
                        List.of(Map.of("type", "text", "text", description)))))
            : description;
    var response =
        http.client()
            .post()
            .uri(http.endpoint("issue").build().toUri())
            .contentType(MediaType.APPLICATION_JSON)
            .body(
                Map.of(
                    "fields",
                    Map.of(
                        "project",
                        Map.of("key", project),
                        "issuetype",
                        Map.of("name", type),
                        "summary",
                        ("پیشنهاد بررسی تکرار مسئله در محصول "
                            + product.substring(0, Math.min(180, product.length()))),
                        "description",
                        body,
                        "labels",
                        List.of(label))))
            .retrieve()
            .body(JsonNode.class);
    if (response == null || !validKey(response.path("key").asText())) throw upstreamFailure();
    return response.path("key").asText();
  }

  public boolean hasRelatesTo(String source, String target) {
    var issue = http.readIssue(source, "issuelinks");
    for (var link : issue.path("fields").path("issuelinks")) {
      var type = link.path("type");
      if (("relates to".equalsIgnoreCase(type.path("outward").asText())
              || "relates to".equalsIgnoreCase(type.path("inward").asText()))
          && (target.equals(link.path("outwardIssue").path("key").asText())
              || target.equals(link.path("inwardIssue").path("key").asText()))) return true;
    }
    return false;
  }

  public void createRelatesTo(String source, String sourceId, String target) {
    if (!validKey(target) || source.equals(target))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "رابطه معتبر نیست.");
    requireWritable.accept(source, sourceId);
    http.readIssue(target, "status"); // Verify the connected account can actually read the target.
    var types = array(http.get(http.endpoint("issueLinkType").build().toUri()), "issueLinkTypes");
    var matches =
        StreamSupport.stream(types.spliterator(), false)
            .filter(
                type ->
                    "relates to".equalsIgnoreCase(type.path("outward").asText())
                        && "relates to".equalsIgnoreCase(type.path("inward").asText()))
            .toList();
    if (matches.size() != 1)
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "نوع رابطه relates to باید در Jira به‌صورت یکتا تعریف شده باشد.");
    requireWritable.accept(source, sourceId);
    http.client()
        .post()
        .uri(http.endpoint("issueLink").build().toUri())
        .contentType(MediaType.APPLICATION_JSON)
        .body(
            Map.of(
                "type",
                Map.of("id", matches.getFirst().path("id").asText()),
                "inwardIssue",
                Map.of("key", source),
                "outwardIssue",
                Map.of("key", target)))
        .retrieve()
        .toBodilessEntity();
  }

  private static String jqlLiteral(String value) {
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }
}
