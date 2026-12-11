package ir.riton.radpa.integration.jira;

import static ir.riton.radpa.application.evidence.EvidenceCapturePorts.*;

import com.fasterxml.jackson.databind.JsonNode;
import ir.riton.radpa.integration.elastic.ErrorLogSearch;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Component
public final class JiraInternalComment implements JiraGateway {
  private static final String REQUEST = "/rest/servicedeskapi/request/{key}";
  private static final Pattern REQUEST_ID = Pattern.compile(
      "(?i)\\breq(?:uest)?[ _-]?id\\b[ \\t]*[:=][ \\t]*([A-Za-z0-9._:-]{1,128})");
  private static final Pattern TRACE_ID = Pattern.compile(
      "(?i)\\btrace[ _-]?id\\b[ \\t]*[:=][ \\t]*([A-Fa-f0-9-]{8,128})");
  private static final Pattern SERVICE = Pattern.compile(
      "(?im)^[ \\t]*service(?:[ _-]?name)?[ \\t]*[:=][ \\t]*([A-Za-z0-9._-]{1,128})[ \\t]*$");
  private static final Pattern ENVIRONMENT = Pattern.compile(
      "(?im)^[ \\t]*(?:environment|env)[ \\t]*[:=][ \\t]*([A-Za-z0-9._-]{1,64})[ \\t]*$");
  private static final Pattern OCCURRED_AT = Pattern.compile(
      "(?im)^[ \\t]*(?:occurred[ _-]?at|event[ _-]?time|timestamp)[ \\t]*[:=][ \\t]*([^\\r\\n]{1,80})[ \\t]*$");
  private final RestClient jira;
  private final ErrorLogSearch logs;
  private final String baseUrl;

  @Value("${RADPA_SOFTWARE_PROJECT:}")
  private String softwareProject;
  @Value("${RADPA_SOFTWARE_COMMENT_ROLE:Administrator}")
  private String softwareRole;

  public boolean softwareIssue(String key) {
    return softwareProject != null && !softwareProject.isBlank() && key.startsWith(softwareProject + "-");
  }

  public JiraInternalComment(@Value("${radpa.jira.servicedesk-url}") String url,
      @Value("${radpa.jira.email}") String username, @Value("${radpa.jira.api-token}") String token,
      ErrorLogSearch logs) {
    this.baseUrl = url;
    var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5)).build());
    factory.setReadTimeout(Duration.ofSeconds(12));
    this.jira = url.isBlank() || username.isBlank() || token.isBlank() ? null
        : RestClient.builder().baseUrl(url).requestFactory(factory)
            .defaultHeaders(headers -> headers.setBasicAuth(username.strip(), token.strip())).build();
    this.logs = logs;
  }

  public boolean configured() {
    return jira != null && logs.configured();
  }

  public boolean configuredFor(String readerUrl) {
    if (!configured() || readerUrl == null || readerUrl.isBlank() || baseUrl == null || baseUrl.isBlank()) return false;
    try {
      var reader = URI.create(readerUrl.strip().replaceAll("/+$", ""));
      var service = URI.create(baseUrl.strip().replaceAll("/+$", ""));
      return reader.equals(service);
    } catch (IllegalArgumentException invalid) {
      return false;
    }
  }

  @Override
  public JiraTicket read(String key) {
    return read(key, null);
  }

  @Override
  public JiraTicket read(String key, String expectedIssueId) {
    requireConfigured();
    try {
      if (softwareIssue(key)) {
        var issue = jira.get().uri("/rest/api/2/issue/{key}?fields=description,status,project", key)
            .retrieve().body(JsonNode.class);
        if (issue == null || !key.equals(issue.path("key").asText())
            || !"software".equals(issue.at("/fields/project/projectTypeKey").asText())
            || expectedIssueId != null && !expectedIssueId.equals(issue.path("id").asText()))
          throw upstreamFailure("هویت تیکت نرم‌افزاری تأیید نشد.");
        String text = issue.at("/fields/description").asText("");
        return new JiraTicket(key, single(REQUEST_ID, text, "Request ID"), single(TRACE_ID, text, "Trace ID"),
            single(SERVICE, text, "service"), single(ENVIRONMENT, text, "environment"), timestamp(text),
            issue.at("/fields/status/name").asText(), null, text);
      }
      var request = jira.get().uri(REQUEST, key).retrieve().body(JsonNode.class);
      if (request == null || !key.equals(request.path("issueKey").asText())
          || expectedIssueId != null && !expectedIssueId.equals(request.path("issueId").asText())) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "هویت تیکت در پاسخ جیرا تأیید نشد.");
      }
      String description = "";
      for (JsonNode field : request.path("requestFieldValues")) {
        if ("description".equals(field.path("fieldId").asText())) {
          description = field.path("value").asText("");
          break;
        }
      }
      String requestId = single(REQUEST_ID, description, "Request ID");
      String traceId = single(TRACE_ID, description, "Trace ID");
      Instant occurredAt = timestamp(description);
      // Ticket creation time is only a fallback for uncorrelated searches. For request/trace
      // IDs, using it would incorrectly hide retained logs when support picks up a ticket late.
      if (occurredAt == null && requestId == null && traceId == null
          && request.path("createdDate").path("epochMillis").canConvertToLong()) {
        occurredAt = Instant.ofEpochMilli(request.path("createdDate").path("epochMillis").asLong());
      }
      return new JiraTicket(key, requestId, traceId, single(SERVICE, description, "service"),
          single(ENVIRONMENT, description, "environment"), occurredAt,
          request.path("currentStatus").path("status").asText(""),
          request.path("serviceDeskId").path("id").asText(request.path("serviceDeskId").asText("")),
          description);
    } catch (RestClientException failure) {
      if (failure instanceof org.springframework.web.client.RestClientResponseException response
          && (response.getStatusCode().value() == 403 || response.getStatusCode().value() == 404)) {
        try {
          if (key != null && key.matches("[A-Z][A-Z0-9]+-[0-9]+")) {
            var project = jira.get().uri("/rest/api/3/project/{project}", key.substring(0, key.indexOf('-')))
                .retrieve().body(JsonNode.class);
            if (project != null && project.hasNonNull("projectTypeKey")
                && !"service_desk".equals(project.path("projectTypeKey").asText())) {
              throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                  "این پروژه درخواست JSM ندارد؛ برای ثبت شواهد خصوصی، کلید یک درخواست Service Management را بدهید.");
            }
          }
        } catch (RestClientException ignored) { /* Report the initial JSM error below. */ }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "حساب ردپا به درخواست JSM دسترسی ندارد.");
      }
      throw upstreamFailure("ارتباط با Jira Service Management ناموفق بود.");
    }
  }

  public static JiraTicket previewTicket(JiraReader.Issue issue) {
    String description = issue.description();
    return new JiraTicket(issue.summary().key(), single(REQUEST_ID, description, "Request ID"),
        single(TRACE_ID, description, "Trace ID"), single(SERVICE, description, "service"),
        single(ENVIRONMENT, description, "environment"), timestamp(description),
        issue.summary().status(), null, description);
  }

  @Override
  public Optional<PublishedComment> findExisting(String key, String marker) {
    requireConfigured();
    int start = 0;
    try {
      for (int page = 0; page < 20; page++) {
        if (softwareIssue(key)) {
          var result = jira.get().uri("/rest/api/2/issue/{key}/comment?startAt={start}&maxResults=50", key, start)
              .retrieve().body(JsonNode.class);
          if (result == null || !result.path("comments").isArray() || !result.path("total").isInt()) break;
          for (var c : result.path("comments")) {
            if (restricted(c) && c.path("body").asText().startsWith(marker + "\n"))
              return Optional.of(new PublishedComment(c.path("id").asText(), c.path("body").asText(), true));
          }
          start += result.path("comments").size();
          if (start >= result.path("total").asInt()) return Optional.empty();
          if (result.path("comments").isEmpty()) break;
          continue;
        }
        var result = jira.get().uri(REQUEST + "/comment?internal=true&public=false&start={start}&limit=50", key, start)
            .retrieve().body(JsonNode.class);
        if (result == null || !result.path("values").isArray()) break;
        var comments = result.path("values");
        for (JsonNode comment : comments) {
          String body = comment.path("body").asText();
          String id = comment.path("id").asText();
          if (isInternal(comment) && body.startsWith(marker + "\n") && id.matches("[0-9]+")) {
            return Optional.of(new PublishedComment(id, body, true));
          }
        }
        if (result.path("isLastPage").asBoolean()) return Optional.empty();
        if (comments.isEmpty()) break;
        start += comments.size();
      }
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "بررسی کامنت‌های داخلی قبلی کامل نشد.");
    } catch (RestClientException failure) {
      throw upstreamFailure("خواندن کامنت‌های داخلی Jira ناموفق بود.");
    }
  }

  @Override
  public PublishedComment addInternalEvidence(String key, String serviceDeskId, String body,
      String filename, byte[] attachment) {
    requireConfigured();
    if (softwareIssue(key)) {
      String comment = body.replace("پیش‌تحلیل، تریس‌ها و متریک‌ها در پیوست JSON هستند.", "");
      var posted = jira.post().uri("/rest/api/2/issue/{key}/comment", key)
          .body(Map.of("body", comment, "visibility", Map.of("type", "role", "value", softwareRole)))
          .retrieve().body(JsonNode.class);
      if (posted == null || !restricted(posted) || !posted.path("id").asText().matches("[0-9]+"))
        throw upstreamFailure("سطح دسترسی کامنت Jira تأیید نشد.");
      return new PublishedComment(posted.path("id").asText(), comment, false);
    }
    if (serviceDeskId == null || !serviceDeskId.matches("[0-9]{1,20}")) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
          "شناسهٔ پورتال سرویس Jira برای پیوست شواهد برنگشت.");
    }
    try {
      var file = new ByteArrayResource(attachment) {
        @Override public String getFilename() { return filename; }
      };
      MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
      form.add("file", file);
      var temporary = jira.post().uri("/rest/servicedeskapi/servicedesk/{id}/attachTemporaryFile", serviceDeskId)
          .header("X-ExperimentalApi", "opt-in").header("X-Atlassian-Token", "no-check")
          .contentType(MediaType.MULTIPART_FORM_DATA)
          .body(form).retrieve().body(JsonNode.class);
      String temporaryId = temporaryId(temporary);
      if (!temporaryId.matches("[A-Za-z0-9._-]{1,128}")) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
            "Jira شناسهٔ موقت پیوست را تأیید نکرد؛ چیزی به تیکت اضافه نشد.");
      }
      var posted = jira.post().uri(REQUEST + "/attachment", key)
          .header("X-ExperimentalApi", "opt-in").header("X-Atlassian-Token", "no-check")
          .body(Map.of("additionalComment", Map.of("body", body), "public", false,
              "temporaryAttachmentIds", List.of(temporaryId)))
          .retrieve().body(JsonNode.class);
      JsonNode comment = posted == null ? null : posted.path("comment");
      if (comment == null || !isInternal(comment) || !comment.path("id").asText().matches("[0-9]+")) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "جیرا داخلی بودن کامنت را تأیید نکرد.");
      }
      return new PublishedComment(comment.path("id").asText(), comment.path("body").asText(), false);
    } catch (RestClientException failure) {
      throw upstreamFailure("ارتباط با Jira یا ثبت کامنت داخلی تأیید نشد.");
    }
  }

  public synchronized Result publish(String key) {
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
    return description != null
        && REQUEST_ID.matcher(description).results().map(match -> match.group(1)).distinct().count() == 1;
  }

  public static boolean hasCorrelationId(String description) {
    return description != null && (REQUEST_ID.matcher(description).find() || TRACE_ID.matcher(description).find());
  }

  private static String temporaryId(JsonNode response) {
    if (response == null) return "";
    JsonNode values = response.path("temporaryAttachments");
    if (values.isArray() && !values.isEmpty()) return values.get(0).path("temporaryAttachmentId").asText("");
    if (response.isArray() && !response.isEmpty()) return response.get(0).path("temporaryAttachmentId").asText("");
    return response.path("temporaryAttachmentId").asText("");
  }

  private static String single(Pattern pattern, String text, String field) {
    var values = new LinkedHashSet<String>();
    pattern.matcher(text).results().forEach(match -> values.add(match.group(1).strip()));
    if (values.size() > 1) {
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
          "مقدار " + field + " در شرح تیکت متعارض است.");
    }
    return values.stream().findFirst().orElse(null);
  }

  private static Instant timestamp(String description) {
    String value = single(OCCURRED_AT, description, "زمان رخداد");
    if (value == null) return null;
    try {
      return OffsetDateTime.parse(value).toInstant();
    } catch (RuntimeException ignored) {
      try {
        return Instant.parse(value);
      } catch (RuntimeException invalid) {
        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
            "زمان رخداد باید ISO-8601 همراه منطقهٔ زمانی باشد.");
      }
    }
  }

  private static boolean isInternal(JsonNode comment) {
    return comment.path("public").isBoolean() && !comment.path("public").asBoolean();
  }

  private boolean restricted(JsonNode comment) {
    return "role".equals(comment.at("/visibility/type").asText())
        && softwareRole.equals(comment.at("/visibility/value").asText());
  }

  private void requireConfigured() {
    if (jira == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
          "نشانی و حساب کارشناس Jira Service Management تنظیم نشده‌اند.");
    }
  }

  private static ResponseStatusException upstreamFailure(String message) {
    return new ResponseStatusException(HttpStatus.BAD_GATEWAY, message);
  }

  private static Result result(String key, String requestId, JsonNode comment, boolean alreadyPosted) {
    if (comment == null || !isInternal(comment) || !comment.path("id").asText().matches("[0-9]+")) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "جیرا داخلی بودن کامنت را تأیید نکرد.");
    }
    return new Result(key, requestId, comment.path("id").asText(), comment.path("body").asText(), alreadyPosted);
  }

  public record Result(String issueKey, String requestId, String commentId, String comment, boolean alreadyPosted) {}
}
