package ir.riton.radpa.integration.jira;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

@Component
@EnableConfigurationProperties(JiraProperties.class)
final class AtlassianJiraReader implements JiraIntakeReader {
  private static final int PAGE_SIZE = 25;
  private static final int COMMENT_LIMIT = 20;
  private final JiraProperties settings;
  private final URI apiBase;
  private final URI browseBase;
  private final RestClient client;

  AtlassianJiraReader(JiraProperties settings) {
    this.settings = settings;
    if (settings.baseUrl().isBlank() || !provider().equals(settings.provider())) {
      apiBase = null;
      browseBase = null;
      client = null;
      return;
    }
    apiBase = baseUri(settings.baseUrl());
    browseBase = settings.browseUrl().isBlank() ? apiBase : baseUri(settings.browseUrl());
    if (settings.apiVersion() != 2 && settings.apiVersion() != 3) {
      throw new IllegalArgumentException("Jira API version must be 2 or 3.");
    }
    if (!"none".equals(settings.authMode()) && !"https".equalsIgnoreCase(apiBase.getScheme())) {
      throw new IllegalArgumentException("Jira authentication requires an HTTPS API URL.");
    }
    var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(4)).followRedirects(HttpClient.Redirect.NEVER).build());
    factory.setReadTimeout(Duration.ofSeconds(8));
    var builder = RestClient.builder().requestFactory(factory).defaultHeaders(headers -> {
      headers.setAccept(List.of(MediaType.APPLICATION_JSON));
      switch (settings.authMode()) {
        case "basic" -> headers.setBasicAuth(settings.username(), settings.token());
        case "bearer" -> headers.setBearerAuth(settings.token());
        case "none" -> { }
        default -> throw new IllegalArgumentException("Unsupported Jira authentication mode.");
      }
    });
    client = builder.build();
  }

  @Override
  public String provider() {
    return "atlassian";
  }

  @Override
  public boolean configured() {
    return client != null && !settings.jql().isBlank()
        && switch (settings.authMode()) {
          case "basic" -> !settings.username().isBlank() && !settings.token().isBlank();
          case "bearer" -> !settings.token().isBlank();
          case "none" -> true;
          default -> false;
        };
  }

  @Override
  public Page list(String cursor) {
    requireConfigured();
    boolean cloud = settings.apiVersion() == 3;
    int offset = cloud || cursor == null ? 0 : offset(cursor);
    var query = endpoint("search").queryParam("jql", "{jql}")
        .queryParam("fields", "summary,status").queryParam("maxResults", PAGE_SIZE);
    URI uri;
    if (cloud) {
      query.pathSegment("jql");
      if (cursor != null) query.queryParam("nextPageToken", "{cursor}");
      uri = query.encode().buildAndExpand(Map.of("jql", settings.jql(), "cursor", cursor == null ? "" : cursor)).toUri();
    } else {
      uri = query.queryParam("startAt", offset).encode().buildAndExpand(settings.jql()).toUri();
    }
    var result = get(uri);
    var issues = new ArrayList<Summary>();
    for (var item : array(result, "issues")) issues.add(summary(item));
    String next = cloud ? result.path("nextPageToken").asText("") : "";
    if (!cloud && !issues.isEmpty() && (long) offset + issues.size() < result.path("total").asLong()) {
      next = Long.toString((long) offset + issues.size());
    }
    return new Page(List.copyOf(issues), next.isBlank() || next.equals(cursor) ? null : next);
  }

  @Override
  public Issue read(String key) {
    var result = readIssue(key, "summary,status,description");
    var summary = summary(result);
    var browse = browseUrl(summary.key());
    String description = text(result.path("fields").path("description"));
    try {
      var comments = readComments(summary.key());
      return new Issue(summary, description, comments.entries(), comments.total(), true, browse);
    } catch (ResponseStatusException unavailable) {
      return new Issue(summary, description, List.of(), 0, false, browse);
    }
  }

  @Override
  public IntakeIssue readForIntake(String key) {
    var issue = readIssue(key, "summary,status,description,reporter,project");
    var fields = issue.path("fields");
    var status = fields.path("status");
    var reporter = actorId(fields.path("reporter"));
    var projectType = fields.path("project").path("projectTypeKey").asText();
    var issueId = issue.path("id").asText();
    if (issueId.isBlank()) throw upstreamFailure();
    boolean closed = "done".equals(status.path("statusCategory").path("key").asText());
    var replies = reporter.isBlank() ? List.<CustomerReply>of() : customerReplies(key, reporter, projectType);
    var summary = summary(issue);
    return new IntakeIssue(issueId, summary, text(fields.path("description")),
        status.path("id").asText(), closed, replies, browseUrl(summary.key()), projectType);
  }

  private URI browseUrl(String key) {
    return UriComponentsBuilder.fromUri(browseBase).pathSegment("browse", key).build(true).toUri();
  }

  private JsonNode readIssue(String key, String fields) {
    requireConfigured();
    if (!validKey(key)) throw new IllegalArgumentException("کلید تیکت Jira معتبر نیست.");
    return get(endpoint("issue", key).queryParam("fields", fields).build().toUri());
  }

  private List<CustomerReply> customerReplies(String key, String reporter, String projectType) {
    var replies = new ArrayList<CustomerReply>();
    int start = 0;
    while (true) {
      var page = get(endpoint("issue", key, "comment").queryParam("startAt", start)
          .queryParam("maxResults", 100).build().toUri());
      var comments = array(page, "comments");
      if (page.path("startAt").asInt(start) != start || !page.path("total").canConvertToInt())
        throw upstreamFailure();
      for (var entry : comments) {
        var author = entry.path("author");
        var visibility = entry.path("visibility");
        var publicFlag = entry.path("jsdPublic");
        boolean publicReply = publicFlag.isBoolean() ? publicFlag.asBoolean()
            : "software".equals(projectType) || "business".equals(projectType);
        if (visibility.isObject() || !publicReply || !reporter.equals(actorId(author))) continue;
        var id = entry.path("id").asText();
        var body = text(entry.path("body"));
        if (!id.isBlank() && !body.isBlank()) {
          replies.add(new CustomerReply(id, author.path("displayName").asText(), body,
              commentTime(entry.path("created").asText())));
        }
      }
      start += comments.size();
      if (start >= page.path("total").asInt()) break;
      if (comments.isEmpty()) throw upstreamFailure();
    }
    return replies.stream().sorted(Comparator.comparing(CustomerReply::created)).toList();
  }

  private String actorId(JsonNode user) {
    return settings.apiVersion() == 3 ? user.path("accountId").asText()
        : user.path("key").asText(user.path("name").asText());
  }

  private static Instant commentTime(String value) {
    try {
      return OffsetDateTime.parse(value.replaceFirst("([+-]\\d{2})(\\d{2})$", "$1:$2")).toInstant();
    } catch (DateTimeParseException e) {
      throw upstreamFailure();
    }
  }

  private IssueComments readComments(String key) {
    var commentQuery = endpoint("issue", key, "comment").queryParam("maxResults", COMMENT_LIMIT);
    if (settings.apiVersion() == 3) commentQuery.queryParam("orderBy", "-created");
    var response = get(commentQuery.build().toUri());
    var comments = new ArrayList<Comment>();
    var entries = array(response, "comments");
    int first = Math.max(0, entries.size() - COMMENT_LIMIT);
    for (int i = first; i < entries.size(); i++) {
      var entry = entries.get(i);
      comments.add(new Comment(entry.path("author").path("displayName").asText(),
          entry.path("created").asText(), text(entry.path("body"))));
    }
    return new IssueComments(List.copyOf(comments), Math.max(entries.size(), response.path("total").asInt()));
  }

  private record IssueComments(List<Comment> entries, int total) {}

  private UriComponentsBuilder endpoint(String... path) {
    return UriComponentsBuilder.fromUri(apiBase).pathSegment("rest", "api", Integer.toString(settings.apiVersion()))
        .pathSegment(path);
  }

  private JsonNode get(URI uri) {
    try {
      var result = client.get().uri(uri).retrieve().body(JsonNode.class);
      if (result != null && result.isObject()) return result;
    } catch (RestClientResponseException e) {
      int status = e.getStatusCode().value();
      if (status == 404) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "تیکت یا مسیر Jira در دسترس نیست.");
      if (status == 401 || status == 403) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "دسترسی حساب اتصال در Jira را بررسی کنید.");
      }
      if (status == 429) {
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Jira درخواست‌های زیادی دریافت کرده است. کمی بعد دوباره تلاش کنید.");
      }
    } catch (RestClientException e) {
      throw upstreamFailure();
    }
    throw upstreamFailure();
  }

  private static JsonNode array(JsonNode result, String field) {
    var value = result.path(field);
    if (!value.isArray()) throw upstreamFailure();
    return value;
  }

  private static Summary summary(JsonNode issue) {
    String key = issue.path("key").asText();
    if (!validKey(key) || !issue.path("fields").isObject()) throw upstreamFailure();
    var fields = issue.path("fields");
    return new Summary(key, fields.path("summary").asText(), fields.path("status").path("name").asText());
  }

  private static boolean validKey(String key) {
    return key.matches("[A-Za-z][A-Za-z0-9_]{0,62}-[0-9]{1,20}");
  }

  private static String text(JsonNode body) {
    if (body.isTextual()) return body.textValue();
    var result = new StringBuilder();
    appendText(body, result);
    return result.toString().strip();
  }

  private static void appendText(JsonNode node, StringBuilder result) {
    String type = node.path("type").asText();
    switch (type) {
      case "text" -> result.append(node.path("text").asText());
      case "mention", "emoji", "status" -> result.append(node.path("attrs").path("text").asText());
      case "hardBreak" -> result.append('\n');
      default -> {
        for (var child : node.path("content")) appendText(child, result);
        if (List.of("paragraph", "heading", "codeBlock", "tableRow").contains(type)) result.append('\n');
      }
    }
  }

  private static int offset(String cursor) {
    if (!cursor.matches("[0-9]{1,9}")) throw new IllegalArgumentException("صفحهٔ Jira معتبر نیست.");
    return Integer.parseInt(cursor);
  }

  private static URI baseUri(String value) {
    var uri = URI.create(value.strip().replaceAll("/+$", ""));
    if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
        || uri.getRawFragment() != null || !List.of("http", "https").contains(uri.getScheme())) {
      throw new IllegalArgumentException("Jira URLs must be HTTP(S) base URLs.");
    }
    return uri;
  }

  private void requireConfigured() {
    if (!configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "اتصال Jira تنظیم نشده است.");
  }

  private static ResponseStatusException upstreamFailure() {
    return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "خواندن اطلاعات از Jira انجام نشد.");
  }
}
