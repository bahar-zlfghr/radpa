package ir.riton.radpa.integration.jira;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Component
public final class JiraCloudClient {
  private static final String SITE = "https://radpa-echo.atlassian.net";
  private static final String INVOICE_LABEL = "radpa-case-invoice";
  private static final String SANITIZED_LABEL = "radpa-sanitized";

  public static final String ISSUE_KEY = "RADPA-1";
  public static final String ISSUE_URL = SITE + "/browse/" + ISSUE_KEY;
  public static final String APPROVED_TITLE = "خطا هنگام ذخیرهٔ فاکتور فروش";
  public static final String APPROVED_DESCRIPTION =
      "در سامانهٔ فروش، بعد از تکمیل فاکتور و کلیک روی «ذخیره»، پیام «خطایی رخ داد» نمایش داده می‌شود "
          + "و فاکتور ذخیره نمی‌شود. این مشکل امروز دو بار رخ داده است.";
  public static final String EVIDENCE_KEY = "RADPA-3";
  public static final String EVIDENCE_URL = SITE + "/browse/" + EVIDENCE_KEY;
  public static final String EVIDENCE_TITLE = "سابقهٔ نمونهٔ خطا در ثبت فاکتور فروش";
  public static final String EVIDENCE_DESCRIPTION =
      "در این سابقهٔ ساختگی، پشتیبان فقط با ساعت تقریبی رخداد و شناسهٔ یک فاکتور آزمایشی توانست "
          + "رخداد مربوط به عملیات ذخیره را در محیط تست پیدا کند.";

  private static final String ISSUE = "/rest/api/3/issue/" + ISSUE_KEY;
  private static final String EVIDENCE_ISSUE = "/rest/api/3/issue/" + EVIDENCE_KEY;
  private static final String APPROVAL_FIELDS = "?fields=summary,description,status,labels,updated";
  private static final List<String> INTAKE_FIELDS = List.of(
      "summary", "description", "status", "labels", "priority", "created", "updated");
  private final RestClient client;
  private final boolean configured;

  @Autowired
  public JiraCloudClient(
      @Value("${radpa.jira.email}") String email,
      @Value("${radpa.jira.api-token}") String token) {
    this(buildClient(email.strip(), token.strip()), !email.isBlank() && !token.isBlank());
  }

  JiraCloudClient(RestClient client, boolean configured) {
    this.client = client;
    this.configured = configured;
  }

  public boolean configured() {
    return configured;
  }

  public Ticket readTicket() {
    checkConfigured();
    try {
      JsonNode result = requireBody(client.get()
          .uri(ISSUE + APPROVAL_FIELDS)
          .retrieve().body(JsonNode.class));
      var fields = result.path("fields");
      String key = result.path("key").asText();
      String id = result.path("id").asText();
      if (!ISSUE_KEY.equals(key) || !"10003".equals(id)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "هویت تیکت آزمایشی در جیرا تأیید نشد.");
      }
      String summary = fields.path("summary").asText();
      String version = fields.path("updated").asText();
      String status = fields.path("status").path("statusCategory").path("key").asText();
      return new Ticket(
          version, status, APPROVED_TITLE.equals(summary),
          APPROVED_DESCRIPTION.equals(plainParagraph(fields.path("description"))),
          hasLabel(fields, "radpa-test") && hasLabel(fields, SANITIZED_LABEL)
              && hasLabel(fields, INVOICE_LABEL)
              && !hasLabel(fields, "radpa-urgent"));
    } catch (RestClientException e) {
      throw upstreamFailure(e, false);
    }
  }

  public Optional<String> readEvidenceVersion() {
    checkConfigured();
    try {
      var result = requireBody(client.get()
          .uri(EVIDENCE_ISSUE + APPROVAL_FIELDS)
          .retrieve().body(JsonNode.class));
      var fields = result.path("fields");
      String version = fields.path("updated").asText();
      boolean approved = EVIDENCE_KEY.equals(result.path("key").asText())
          && "10005".equals(result.path("id").asText())
          && EVIDENCE_TITLE.equals(fields.path("summary").asText())
          && EVIDENCE_DESCRIPTION.equals(plainParagraph(fields.path("description")))
          && "done".equals(fields.path("status").path("statusCategory").path("key").asText())
          && hasLabel(fields, "radpa-history")
          && hasLabel(fields, SANITIZED_LABEL)
          && hasLabel(fields, INVOICE_LABEL);
      return approved && !version.isBlank() ? Optional.of(version) : Optional.empty();
    } catch (RestClientResponseException e) {
      if (e.getStatusCode().value() == 404) {
        return Optional.empty();
      }
      throw upstreamFailure(e, false);
    } catch (RestClientException e) {
      throw upstreamFailure(e, false);
    }
  }

  public Optional<String> findExistingComment() {
    return findComment(ISSUE, text -> JiraQuestions.isAutomationComment(text) || text.startsWith("ردپا · لطفاً خطا را"));
  }

  public IssuePage readPage(String nextPageToken) {
    checkConfigured();
    var request = new LinkedHashMap<String, Object>();
    request.put("jql", "project = RADPA AND (labels IS EMPTY OR labels NOT IN (\"radpa-history\")) "
        + "ORDER BY updated DESC, key DESC");
    request.put("fields", INTAKE_FIELDS);
    request.put("maxResults", 25);
    if (nextPageToken != null) {
      request.put("nextPageToken", nextPageToken);
    }
    try {
      var result = requireBody(client.post().uri("/rest/api/3/search/jql")
          .contentType(MediaType.APPLICATION_JSON).body(request).retrieve().body(JsonNode.class));
      if (!result.path("issues").isArray()) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "فهرست تیکت‌ها از جیرا دریافت نشد.");
      }
      var issues = new ArrayList<IntakeIssue>();
      for (JsonNode node : result.path("issues")) {
        parseIntake(node).ifPresent(issues::add);
      }
      String token = result.path("nextPageToken").asText("");
      return new IssuePage(List.copyOf(issues),
          result.path("isLast").asBoolean() || token.isBlank() ? null : token);
    } catch (RestClientException e) {
      throw upstreamFailure(e, false);
    }
  }

  Optional<IntakeIssue> readIntakeIssue(String id) {
    checkConfigured();
    try {
      return parseIntake(requireBody(client.get()
          .uri(intakePath(id) + "?fields=" + String.join(",", INTAKE_FIELDS))
          .retrieve().body(JsonNode.class))).filter(ticket -> ticket.id().equals(id));
    } catch (RestClientException e) {
      throw upstreamFailure(e, false);
    }
  }

  Set<String> readableIssueIds(List<String> ids) {
    checkConfigured();
    try {
      var result = requireBody(client.post().uri("/rest/api/3/issue/bulkfetch")
          .contentType(MediaType.APPLICATION_JSON)
          .body(Map.of("issueIdsOrKeys", ids, "fields", List.of("updated")))
          .retrieve().body(JsonNode.class));
      var issues = result.path("issues");
      if (!issues.isArray()) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "وضعیت دسترسی تیکت‌ها از جیرا دریافت نشد.");
      }
      var readable = new LinkedHashSet<String>();
      for (JsonNode issue : issues) {
        if (!deleted(issue)) readable.add(issue.path("id").asText());
      }
      return Set.copyOf(readable);
    } catch (RestClientException e) {
      throw upstreamFailure(e, false);
    }
  }

  boolean issueIsReadable(String id) {
    checkConfigured();
    try {
      var result = requireBody(client.get().uri(intakePath(id) + "?fields=updated")
          .retrieve().body(JsonNode.class));
      if (!id.equals(result.path("id").asText())) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "شناسهٔ تیکت در پاسخ جیرا معتبر نیست.");
      }
      return !deleted(result);
    } catch (RestClientResponseException e) {
      if (e.getStatusCode().value() == 404) return false;
      throw upstreamFailure(e, false);
    } catch (RestClientException e) {
      throw upstreamFailure(e, false);
    }
  }

  private static boolean deleted(JsonNode issue) {
    return issue.path("deleted").asBoolean() || issue.path("fields").path("deleted").asBoolean();
  }

  Optional<String> findAutomationComment(String id) {
    return findComment(intakePath(id), JiraQuestions::isAutomationComment);
  }

  String postAutomationComment(IntakeIssue issue, JiraReply reply) {
    if (!issue.canAutoComment()) {
      throw new IllegalArgumentException("Invalid Jira automation target.");
    }
    return postComment(intakePath(issue.id()), reply.comment());
  }

  private Optional<String> findComment(String issuePath, Predicate<String> matches) {
    checkConfigured();
    try {
      int start = 0;
      for (int page = 0; page < 20; page++) {
        var result = requireBody(client.get().uri(issuePath + "/comment?startAt={start}&maxResults=50", start)
            .retrieve().body(JsonNode.class));
        var comments = result.path("comments");
        var total = result.path("total");
        if (!comments.isArray() || !total.canConvertToInt()) {
          break;
        }
        for (JsonNode comment : comments) {
          String id = comment.path("id").asText();
          if (id.matches("[0-9]+") && matches.test(plainParagraph(comment.path("body")))) {
            return Optional.of(id);
          }
        }
        start += comments.size();
        if (start >= total.asInt()) {
          return Optional.empty();
        }
        if (comments.isEmpty()) {
          break;
        }
      }
      throw new ResponseStatusException(HttpStatus.CONFLICT, "بررسی کامنت‌های پیشین کامل نشد.");
    } catch (RestClientException e) {
      throw upstreamFailure(e, false);
    }
  }

  public String postApprovedComment(JiraReply reply) {
    return postComment(ISSUE, reply.comment());
  }

  private String postComment(String issuePath, String comment) {
    checkConfigured();
    try {
      var text = Map.of("type", "text", "text", comment);
      var paragraph = Map.of("type", "paragraph", "content", List.of(text));
      var body = Map.of("version", 1, "type", "doc", "content", List.of(paragraph));
      var result = requireBody(client.post().uri(issuePath + "/comment")
          .contentType(MediaType.APPLICATION_JSON)
          .body(Map.of("body", body)).retrieve().body(JsonNode.class));
      String id = result.path("id").asText();
      if (!id.matches("[0-9]+")) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "شناسهٔ کامنت تأیید نشد. دوباره تلاش کنید.");
      }
      return id;
    } catch (RestClientException e) {
      throw upstreamFailure(e, true);
    }
  }

  private static String intakePath(String id) {
    if (!id.matches("[0-9]{1,32}")) {
      throw new IllegalArgumentException("Invalid Jira issue ID.");
    }
    return "/rest/api/3/issue/" + id;
  }

  private static Optional<IntakeIssue> parseIntake(JsonNode issue) {
    var fields = issue.path("fields");
    String key = issue.path("key").asText();
    String id = issue.path("id").asText();
    var labels = new LinkedHashSet<String>();
    fields.path("labels").forEach(label -> labels.add(label.asText()));
    if (!id.matches("[0-9]{1,32}") || !key.matches("RADPA-[1-9][0-9]{0,20}")
        || labels.contains("radpa-history") || EVIDENCE_KEY.equals(key)) {
      return Optional.empty();
    }
    var description = new StringBuilder();
    appendText(fields.path("description"), description);
    String priority = fields.path("priority").path("name").asText();
    boolean urgent = labels.contains("radpa-urgent") || "Highest".equalsIgnoreCase(priority)
        || "High".equalsIgnoreCase(priority);
    var status = fields.path("status");
    return Optional.of(new IntakeIssue(id, key, fields.path("summary").asText(), description.toString().strip(),
        status.path("statusCategory").path("key").asText(), status.path("name").asText(), urgent,
        Set.copyOf(labels), fields.path("updated").asText(),
        timestamp(fields.path("created").asText()).orElseGet(System::currentTimeMillis)));
  }

  private static void appendText(JsonNode node, StringBuilder out) {
    int remaining = 10000 - out.length();
    if (remaining <= 0) return;
    if (node.isTextual() || "text".equals(node.path("type").asText())) {
      String text = node.isTextual() ? node.asText() : node.path("text").asText();
      out.append(text, 0, Math.min(remaining, text.length()));
      return;
    }
    for (JsonNode child : node.path("content")) {
      appendText(child, out);
    }
    if (out.length() < 10000 && Set.of("paragraph", "heading", "hardBreak").contains(node.path("type").asText())) {
      out.append('\n');
    }
  }

  private static Optional<Long> timestamp(String date) {
    try {
      return Optional.of(OffsetDateTime.parse(date.replaceFirst("([+-][0-9]{2})([0-9]{2})$", "$1:$2"))
          .toInstant().toEpochMilli());
    } catch (DateTimeParseException e) {
      return Optional.empty();
    }
  }

  private static RestClient buildClient(String email, String token) {
    var http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofSeconds(8)).build();
    var factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(Duration.ofSeconds(20));
    return RestClient.builder().baseUrl(SITE).requestFactory(factory)
        .defaultHeaders(headers -> {
          if (!email.isBlank() && !token.isBlank()) {
            headers.setBasicAuth(email, token);
          }
        }).build();
  }

  private static boolean hasLabel(JsonNode fields, String label) {
    for (JsonNode candidate : fields.path("labels")) {
      if (label.equals(candidate.asText())) {
        return true;
      }
    }
    return false;
  }

  private static String plainParagraph(JsonNode doc) {
    var paragraphs = doc.path("content");
    var paragraph = paragraphs.path(0);
    var nodes = paragraph.path("content");
    if (!"doc".equals(doc.path("type").asText()) || !paragraphs.isArray() || paragraphs.size() != 1
        || !"paragraph".equals(paragraph.path("type").asText()) || !nodes.isArray()) {
      return "";
    }
    var text = new StringBuilder();
    for (JsonNode node : nodes) {
      if (!"text".equals(node.path("type").asText()) || !node.path("text").isTextual()) {
        return "";
      }
      text.append(node.path("text").asText());
    }
    return text.toString();
  }

  private void checkConfigured() {
    if (!configured) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "ایمیل و توکن Jira در محیط اجرای ردپا تنظیم نشده‌اند.");
    }
  }

  private static JsonNode requireBody(JsonNode result) {
    if (result == null || !result.isObject()) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "پاسخ معتبر از جیرا دریافت نشد.");
    }
    return result;
  }

  private static ResponseStatusException upstreamFailure(RestClientException error, boolean write) {
    if (error instanceof RestClientResponseException response) {
      int status = response.getStatusCode().value();
      if (status == 429) {
        throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "سقف درخواست‌های جیرا پر شده است.");
      }
      if (status == 401 || status == 403) {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "دسترسی حساب یا توکن جیرا را بررسی کنید.");
      }
      if (status == 404) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "تیکت آزمایشی در دسترس حساب جیرا نیست.");
      }
    }
    return new ResponseStatusException(HttpStatus.BAD_GATEWAY, write
        ? "ثبت کامنت تأیید نشد. تلاش دوباره، کامنت‌های قبلی را هم بررسی می‌کند."
        : "ارتباط با جیرا برقرار نشد.");
  }

  public record Ticket(String version, String status, boolean approvedTitle, boolean approvedDescription,
                       boolean demoLabels) {
    public boolean canApprove() {
      return approvedTitle && approvedDescription && demoLabels && "new".equals(status) && !version.isBlank();
    }
  }

  public record IssuePage(List<IntakeIssue> issues, String nextPageToken) {}

  public record IntakeIssue(String id, String key, String title, String description, String status,
                            String statusName, boolean urgent, Set<String> labels, String updated,
                            long createdAt) {
    Optional<Long> updatedAt() {
      return timestamp(updated);
    }

    boolean canAutoComment() {
      return !ISSUE_KEY.equals(key) && !"10003".equals(id) && "new".equals(status) && !urgent
          && !updated.isBlank() && updated.length() <= 64
          && labels.containsAll(Set.of("radpa-test", SANITIZED_LABEL, "radpa-auto"))
          && !labels.contains("radpa-history");
    }
  }
}
