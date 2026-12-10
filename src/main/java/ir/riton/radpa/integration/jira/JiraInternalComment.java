package ir.riton.radpa.integration.jira;

import com.fasterxml.jackson.databind.JsonNode;
import ir.riton.radpa.integration.elastic.ErrorLogSearch;
import java.net.http.HttpClient;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Component
public final class JiraInternalComment {
  private static final String REQUEST = "/rest/servicedeskapi/request/{key}";
  private static final Pattern REQUEST_ID = Pattern.compile(
      "(?im)^[ \\t]*request[ _-]?id[ \\t]*[:=][ \\t]*([A-Za-z0-9._-]{1,128})[ \\t]*$");
  private final RestClient jira;
  private final ErrorLogSearch logs;
  private final String baseUrl;

  public JiraInternalComment(@Value("${radpa.jira.servicedesk-url}") String url,
      @Value("${radpa.jira.email}") String username, @Value("${radpa.jira.api-token}") String token,
      ErrorLogSearch logs) {
    var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5)).build());
    factory.setReadTimeout(Duration.ofSeconds(12));
    this.baseUrl = url;
    this.jira = url.isBlank() || username.isBlank() || token.isBlank() ? null
        : RestClient.builder().baseUrl(url).requestFactory(factory)
            .defaultHeaders(headers -> headers.setBasicAuth(username.strip(), token.strip())).build();
    this.logs = logs;
  }

  public boolean configured() {
    return jira != null && logs.configured();
  }

  public boolean configuredFor(String readerUrl) {
    if (!configured() || readerUrl.isBlank()) return false;
    var reader = URI.create(readerUrl.strip().replaceAll("/+$", ""));
    var service = URI.create(baseUrl.strip().replaceAll("/+$", ""));
    return reader.equals(service);
  }

  public Result publish(String key) {
    return publish(key, null);
  }

  public synchronized Result publish(String key, String expectedIssueId) {
    if (key == null || !key.matches("[A-Z][A-Z0-9]{1,19}-[1-9][0-9]{0,15}")) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "کلید تیکت جیرا معتبر نیست.");
    }
    if (jira == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "نشانی و حساب کارشناس Jira Service Management تنظیم نشده‌اند.");
    }
    try {
      var request = jira.get().uri(REQUEST, key).retrieve().body(JsonNode.class);
      if (request == null || !key.equals(request.path("issueKey").asText())
          || expectedIssueId != null && !expectedIssueId.equals(request.path("issueId").asText())) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "هویت تیکت در پاسخ جیرا تأیید نشد.");
      }
      String requestId = extractRequestId(request);
      String heading = "ردپا | گزارش خطا | Request ID: " + requestId + "\n";
      var existing = existingComment(key, heading);
      if (existing != null) {
        return result(key, requestId, existing, true);
      }
      String body = heading + logs.summarize(requestId);
      var posted = jira.post().uri(REQUEST + "/comment", key)
          .body(Map.of("body", body, "public", false)).retrieve().body(JsonNode.class);
      return result(key, requestId, posted, false);
    } catch (RestClientException failure) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
          "ارتباط با Jira Service Management یا ثبت کامنت داخلی تأیید نشد.");
    }
  }

  private JsonNode existingComment(String key, String heading) {
    int start = 0;
    for (int page = 0; page < 20; page++) {
      var result = jira.get().uri(REQUEST + "/comment?internal=true&public=false&start={start}&limit=50", key, start)
          .retrieve().body(JsonNode.class);
      if (result == null || !result.path("values").isArray()) break;
      var comments = result.path("values");
      for (JsonNode comment : comments) {
        if (isInternal(comment) && comment.path("body").asText().startsWith(heading)) return comment;
      }
      if (result.path("isLastPage").asBoolean()) return null;
      if (comments.isEmpty()) break;
      start += comments.size();
    }
    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "بررسی کامنت‌های داخلی قبلی کامل نشد.");
  }

  private static String extractRequestId(JsonNode request) {
    var ids = new LinkedHashSet<String>();
    for (JsonNode field : request.path("requestFieldValues")) {
      if ("description".equals(field.path("fieldId").asText())) {
        REQUEST_ID.matcher(field.path("value").asText()).results().forEach(match -> ids.add(match.group(1)));
      }
    }
    if (ids.size() != 1) {
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
          "در شرح تیکت باید دقیقاً یک Request ID در خط جداگانه مشخص شود.");
    }
    return ids.iterator().next();
  }

  public static boolean hasRequestId(String description) {
    return REQUEST_ID.matcher(description).results().map(match -> match.group(1)).distinct().count() == 1;
  }

  private static boolean isInternal(JsonNode comment) {
    return comment.path("public").isBoolean() && !comment.path("public").asBoolean();
  }

  private static Result result(String key, String requestId, JsonNode comment, boolean alreadyPosted) {
    if (comment == null || !isInternal(comment) || !comment.path("id").asText().matches("[0-9]+")) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "جیرا داخلی بودن کامنت را تأیید نکرد.");
    }
    return new Result(key, requestId, comment.path("id").asText(), comment.path("body").asText(), alreadyPosted);
  }

  public record Result(String issueKey, String requestId, String commentId, String comment, boolean alreadyPosted) {}
}
