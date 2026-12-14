package ir.riton.radpa.integration.jira;

import static ir.riton.radpa.integration.jira.JiraResponses.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.server.ResponseStatusException;

/** Platform comments: unrestricted customer messages and explicitly role-restricted internal notes. */
final class JiraSoftwareComments {
  private static final String MESSAGE_PROPERTY = "radpa.customer-message";
  private final JiraHttpTransport http;
  private final Supplier<String> internalRole;

  JiraSoftwareComments(JiraHttpTransport http, Supplier<String> internalRole) {
    this.http = http;
    this.internalRole = internalRole;
  }

  boolean publishPublic(String key, String body) {
    var posted = post(key, Map.of(
        "body", JiraRichText.body(body, http.apiVersion()),
        "properties", List.of(Map.of("key", MESSAGE_PROPERTY,
            "value", Map.of("bodyHash", JiraContent.bodyHash(body))))));
    return posted != null && !posted.path("id").asText().isBlank() && unrestricted(posted);
  }

  static boolean isCustomerMessage(JsonNode comment) {
    for (var property : comment.path("properties"))
      if (MESSAGE_PROPERTY.equals(property.path("key").asText())
          && JiraContent.bodyHash(JiraRichText.text(comment.path("body")))
              .equals(property.path("value").path("bodyHash").asText())) return true;
    return false;
  }

  String publicBody(String key, String commentId) {
    var comment = http.get(http.endpoint("issue", key, "comment", commentId).build().toUri());
    if (!commentId.equals(comment.path("id").asText()) || !unrestricted(comment))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "کامنت عمومی متناظر پیدا نشد.");
    return JiraRichText.text(comment.path("body"));
  }

  boolean hasInternalNote(String key, String marker) {
    String role = role();
    int start = 0;
    while (true) {
      var page = http.get(http.endpoint("issue", key, "comment")
          .queryParam("startAt", start).queryParam("maxResults", 100).build().toUri());
      var comments = array(page, "comments");
      if (page.path("startAt").asInt(start) != start || !page.path("total").canConvertToInt())
        throw upstreamFailure();
      for (var comment : comments)
        if (restrictedTo(comment, role)
            && JiraRichText.text(comment.path("body")).startsWith(marker + "\n")) return true;
      start += comments.size();
      if (start >= page.path("total").asInt()) return false;
      if (comments.isEmpty()) throw upstreamFailure();
    }
  }

  void publishInternalNote(String key, String marker, String note) {
    String role = role();
    var posted = post(key, Map.of(
        "body", JiraRichText.body(marker + "\n" + note, http.apiVersion()),
        "visibility", Map.of("type", "role", "value", role)));
    if (posted == null || posted.path("id").asText().isBlank() || !restrictedTo(posted, role))
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
          "ثبت یادداشت محدودشدهٔ Software تأیید نشد؛ نتیجه را در Jira بررسی کنید.");
  }

  private JsonNode post(String key, Map<String, Object> fields) {
    return http.client().post().uri(http.endpoint("issue", key, "comment").build().toUri())
        .contentType(MediaType.APPLICATION_JSON).body(fields).retrieve().body(JsonNode.class);
  }

  private String role() {
    var role = internalRole.get();
    if (role == null || role.isBlank())
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
          "نقش محدودکنندهٔ یادداشت داخلی Software تنظیم نشده است.");
    return role.strip();
  }

  private static boolean restrictedTo(JsonNode comment, String role) {
    return "role".equals(comment.path("visibility").path("type").asText())
        && role.equals(comment.path("visibility").path("value").asText());
  }

  private static boolean unrestricted(JsonNode comment) {
    var visibility = comment.path("visibility");
    var publicFlag = comment.path("jsdPublic");
    return (visibility.isMissingNode() || visibility.isNull())
        && (!publicFlag.isBoolean() || publicFlag.asBoolean());
  }
}
