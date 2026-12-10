package ir.riton.radpa.integration.jira;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraDesk;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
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
  private static final Pattern SINGLE_PROJECT_JQL = Pattern.compile(
      "(?i)^\\s*project\\s*=\\s*(?:\"([^\"]+)\"|([a-z0-9_-]+))(?:\\s+order\\s+by\\s+.+)?\\s*$");
  private final JiraProperties settings;
  private final URI apiBase;
  private final URI browseBase;
  private final RestClient client;
  private volatile DeskFields deskFields;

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
    return search(cursor, PAGE_SIZE, null);
  }

  @Override
  public Page deskPage(String cursor) {
    requireConfigured();
    return search(cursor, 10, getDeskFields());
  }

  @Override
  public DeskOptions deskOptions() {
    requireConfigured();
    var projects = new LinkedHashSet<String>();
    var types = new LinkedHashSet<String>();
    var statuses = new LinkedHashSet<String>();
    var products = new LinkedHashSet<String>();
    var customers = new LinkedHashSet<String>();
    var fields = getDeskFields();
    var allowedValues = new HashMap<String, Set<String>>();
    if (!fields.product().isBlank()) allowedValues.put(fields.product(), products);
    if (!fields.customers().isBlank()) allowedValues.put(fields.customers(), customers);
    var seenFields = new LinkedHashSet<String>();
    boolean complete = true;
    for (var project : deskProjects()) {
      String key = project.path("key").asText();
      if (!key.matches("[A-Za-z][A-Za-z0-9_-]*")) throw upstreamFailure();
      addOption(projects, project.path("name").asText(key));
      var issueTypes = getJson(endpoint("project", key, "statuses").build().toUri());
      if (!issueTypes.isArray()) throw upstreamFailure();
      for (var type : issueTypes) {
        String typeId = type.path("id").asText();
        if (!typeId.matches("[0-9]+")) throw upstreamFailure();
        addOption(types, type.path("name").asText());
        for (var status : array(type, "statuses")) addOption(statuses, status.path("name").asText());
        try {
          forEachPage(endpoint("issue", "createmeta", key, "issuetypes", typeId), "fields", field -> {
            String id = field.path("fieldId").asText(field.path("key").asText());
            var options = allowedValues.get(id);
            if (options != null && field.path("allowedValues").isArray()) {
              seenFields.add(id);
              for (var option : field.path("allowedValues")) addAllowedOption(options, option);
            }
          });
        } catch (ResponseStatusException e) {
          if (!jiraDesk("accessFailed").equals(e.getReason()) && e.getStatusCode() != HttpStatus.NOT_FOUND) throw e;
          complete = false;
        }
      }
    }
    return new DeskOptions(List.copyOf(products), List.copyOf(customers), List.copyOf(types),
        List.copyOf(projects), List.copyOf(statuses), complete && (types.isEmpty() || seenFields.size() == 2));
  }

  private List<JsonNode> deskProjects() {
    var projectClause = SINGLE_PROJECT_JQL.matcher(settings.jql());
    String filter = projectClause.matches()
        ? projectClause.group(1) != null ? projectClause.group(1) : projectClause.group(2)
        : "";
    if (filter.matches("[a-zA-Z0-9_-]+")) {
      try {
        return List.of(get(endpoint("project", filter).build().toUri()));
      } catch (ResponseStatusException e) {
        if (e.getStatusCode() != HttpStatus.NOT_FOUND) throw e;
      }
    }
    var projects = new ArrayList<JsonNode>();
    if (settings.apiVersion() == 3) {
      forEachPage(endpoint("project", "search"), "values", projects::add);
    } else {
      var result = getJson(endpoint("project").build().toUri());
      if (!result.isArray()) throw upstreamFailure();
      result.forEach(projects::add);
    }
    if (filter.isEmpty()) return projects;
    return projects.stream().filter(project -> filter.equalsIgnoreCase(project.path("key").asText())
        || filter.equalsIgnoreCase(project.path("name").asText())).toList();
  }

  private void forEachPage(UriComponentsBuilder endpoint, String listKey, Consumer<JsonNode> consumer) {
    int start = 0;
    while (true) {
      var page = get(endpoint.cloneBuilder().queryParam("startAt", start).queryParam("maxResults", 100).build().toUri());
      var entries = array(page, settings.apiVersion() == 2 && page.has("values") ? "values" : listKey);
      entries.forEach(consumer);
      int next = page.path("startAt").asInt(page.path("start").asInt(start)) + entries.size();
      if (entries.isEmpty() || page.path("isLast").asBoolean(page.path("last").asBoolean())
          || next >= page.path("total").asInt(next)) return;
      if (next <= start) throw upstreamFailure();
      start = next;
    }
  }

  private static void addAllowedOption(Set<String> values, JsonNode option) {
    if (option.path("disabled").asBoolean()) return;
    addOption(values, display(option));
    for (var child : option.path("children")) addAllowedOption(values, child);
  }

  private static void addOption(Set<String> values, String option) {
    if (!option.isBlank()) values.add(option.strip());
  }

  private Page search(String cursor, int pageSize, DeskFields desk) {
    requireConfigured();
    boolean cloud = settings.apiVersion() == 3;
    int offset = cloud || cursor == null ? 0 : offset(cursor);
    var query = endpoint("search").queryParam("jql", "{jql}")
        .queryParam("fields", desk == null ? "summary,status" : desk.query()).queryParam("maxResults", pageSize);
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
    for (var item : array(result, "issues")) {
      var basic = summary(item);
      if (desk == null) {
        issues.add(basic);
      } else {
        var fields = item.path("fields");
        var project = fields.path("project");
        issues.add(new Summary(basic.key(), basic.title(), basic.status(),
            display(fields.path(desk.product())), display(fields.path("priority")), display(fields.path("issuetype")),
            project.path("name").asText(project.path("key").asText()), display(fields.path(desk.customers())),
            browseUrl(basic.key()), "done".equals(fields.path("status").path("statusCategory").path("key").asText())));
      }
    }
    String next = cloud ? result.path("nextPageToken").asText("") : "";
    if (!cloud && !issues.isEmpty() && (long) offset + issues.size() < result.path("total").asLong()) {
      next = Long.toString((long) offset + issues.size());
    }
    return new Page(List.copyOf(issues), next.isBlank() || next.equals(cursor) ? null : next);
  }

  private DeskFields getDeskFields() {
    var cached = deskFields;
    if (cached != null && System.nanoTime() - cached.loadedAt() < Duration.ofMinutes(5).toNanos()) return cached;
    var fields = getJson(endpoint("field").build().toUri());
    if (!fields.isArray()) throw upstreamFailure();
    var result = new DeskFields(customField(fields, "Product"), customField(fields, "Customers"), System.nanoTime());
    deskFields = result;
    return result;
  }

  private static String customField(JsonNode fields, String name) {
    String fallback = "";
    for (var field : fields) {
      var id = field.path("id").asText();
      if (!name.equals(field.path("name").asText()) || !id.matches("customfield_[0-9]+")) continue;
      var schema = field.path("schema");
      String type = schema.path("type").asText();
      if ("option".equals(type) || "option-with-child".equals(type)
          || "array".equals(type) && "option".equals(schema.path("items").asText())) return id;
      if (fallback.isEmpty()) fallback = id;
    }
    return fallback;
  }

  private static String display(JsonNode field) {
    if (field.isArray()) return StreamSupport.stream(field.spliterator(), false)
        .map(AtlassianJiraReader::display).filter(value -> !value.isBlank()).collect(Collectors.joining("، "));
    if (field.isObject()) {
      for (var key : List.of("value", "name", "displayName", "label", "title")) {
        if (field.path(key).isTextual()) return field.path(key).asText();
      }
      return "";
    }
    return field.asText("");
  }

  private record DeskFields(String product, String customers, long loadedAt) {
    String query() {
      return "summary,status,priority,issuetype,project"
          + (product.isEmpty() ? "" : "," + product) + (customers.isEmpty() ? "" : "," + customers);
    }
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
    if (!validKey(key)) throw new IllegalArgumentException(jiraDesk("invalidKey"));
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
    var result = getJson(uri);
    if (!result.isObject()) throw upstreamFailure();
    return result;
  }

  private JsonNode getJson(URI uri) {
    try {
      var result = client.get().uri(uri).retrieve().body(JsonNode.class);
      if (result != null) return result;
    } catch (RestClientResponseException e) {
      int status = e.getStatusCode().value();
      if (status == 404) throw new ResponseStatusException(HttpStatus.NOT_FOUND, jiraDesk("notFound"));
      if (status == 401 || status == 403) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, jiraDesk("accessFailed"));
      }
      if (status == 429) {
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, jiraDesk("rateLimited"));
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
    if (!cursor.matches("[0-9]{1,9}")) throw new IllegalArgumentException(jiraDesk("invalidPage"));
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
    if (!configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, jiraDesk("notConfigured"));
  }

  private static ResponseStatusException upstreamFailure() {
    return new ResponseStatusException(HttpStatus.BAD_GATEWAY, jiraDesk("readFailed"));
  }
}
