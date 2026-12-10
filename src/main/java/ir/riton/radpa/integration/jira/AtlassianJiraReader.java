package ir.riton.radpa.integration.jira;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraDesk;
import static ir.riton.radpa.i18n.ScenarioMessages.jiraReview;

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
public final class AtlassianJiraReader implements JiraIntakeReader {
  private static final int PAGE_SIZE = 25;
  private static final int COMMENT_LIMIT = 20;
  private static final Pattern SINGLE_PROJECT_JQL = Pattern.compile(
      "(?i)^\\s*project\\s*=\\s*(?:\"([^\"]+)\"|([a-z0-9_-]+))(?:\\s+order\\s+by\\s+.+)?\\s*$");
  private static final JdkClientHttpRequestFactory REQUESTS = requestFactory();
  private final JiraProperties settings;
  private final URI apiBase;
  private final URI browseBase;
  private final RestClient client;
  private volatile DeskFields deskFields;
  @org.springframework.beans.factory.annotation.Value("${radpa.jira.product-field:}") private String productField="";
  @org.springframework.beans.factory.annotation.Value("${radpa.jira.customers-field:}") private String customersField="";
  private JiraWriteGuard writeGuard = new JiraWriteGuard(null, "");

  @org.springframework.beans.factory.annotation.Autowired
  public void setWriteGuard(JiraWriteGuard guard) { this.writeGuard = guard; }

  public void requireWritable(String key, String expectedId) {
    var issue = readIssue(key, "status");
    String id = issue.path("id").asText();
    if (id.isBlank() || expectedId != null && !expectedId.equals(id))
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, jiraReview("sourceMismatch"));
    var status = issue.path("fields").path("status");
    writeGuard.requireWritable(id, status.path("id").asText(), closedCustomerMessageIssue(status));
  }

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
    var builder = RestClient.builder().requestFactory(REQUESTS).defaultHeaders(headers -> {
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

  private static JdkClientHttpRequestFactory requestFactory() {
    var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(4)).followRedirects(HttpClient.Redirect.NEVER).build());
    factory.setReadTimeout(Duration.ofSeconds(8));
    return factory;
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

  public boolean inConfiguredScope(String key) {
    requireConfigured();
    if (!validKey(key)) return false;
    String scope = settings.jql().replaceFirst("(?is)(?:^|\\s+)order\\s+by\\s+.*$", "").strip();
    String jql = (scope.isEmpty() ? "" : "(" + scope + ") AND ") + "key = " + jqlLiteral(key);
    var query = endpoint("search");
    if (settings.apiVersion() == 3) query.pathSegment("jql");
    var page = get(query.queryParam("jql", "{jql}").queryParam("fields", "summary")
        .queryParam("maxResults", 1).encode().buildAndExpand(jql).toUri());
    return StreamSupport.stream(array(page, "issues").spliterator(), false)
        .anyMatch(issue -> key.equals(issue.path("key").asText()));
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
    var priorities = new LinkedHashSet<String>();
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
            if ("priority".equals(id)) {
              for (var option : field.path("allowedValues")) addAllowedOption(priorities, option);
              return;
            }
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
        List.copyOf(projects), List.copyOf(statuses), List.copyOf(priorities),
        complete && (types.isEmpty() || seenFields.size() == 2));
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
        issues.add(deskSummary(basic, item.path("fields"), desk));
      }
    }
    String next = cloud ? result.path("nextPageToken").asText("") : "";
    if (!cloud && !issues.isEmpty() && (long) offset + issues.size() < result.path("total").asLong()) {
      next = Long.toString((long) offset + issues.size());
    }
    return new Page(List.copyOf(issues), next.isBlank() || next.equals(cursor) ? null : next);
  }

  private Summary deskSummary(Summary basic, JsonNode fields, DeskFields desk) {
    var project = fields.path("project");
    return new Summary(basic.key(), basic.title(), basic.status(),
        display(fields.path(desk.product())), display(fields.path("priority")), display(fields.path("issuetype")),
        project.path("name").asText(project.path("key").asText()), display(fields.path(desk.customers())),
        labels(fields.path("labels")), browseUrl(basic.key()),
        "done".equals(fields.path("status").path("statusCategory").path("key").asText()));
  }

  private DeskFields getDeskFields() {
    var cached = deskFields;
    if (cached != null && System.nanoTime() - cached.loadedAt() < Duration.ofMinutes(5).toNanos()) return cached;
    var fields = getJson(endpoint("field").build().toUri());
    if (!fields.isArray()) throw upstreamFailure();
    var result = new DeskFields(configuredField(productField, fields, "Product"), configuredField(customersField, fields, "Customers"), System.nanoTime());
    deskFields = result;
    return result;
  }

  private static String configuredField(String configured,JsonNode fields,String name) {
    if (configured.isBlank()) return customField(fields,name);
    if (!configured.matches("customfield_[0-9]+") || StreamSupport.stream(fields.spliterator(),false)
        .noneMatch(f->configured.equals(f.path("id").asText())))
      throw new ResponseStatusException(HttpStatus.CONFLICT,"نگاشت فیلد "+name+" در Jira معتبر نیست.");
    return configured;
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

  private static List<String> labels(JsonNode value) {
    if (!value.isArray()) return List.of();
    return StreamSupport.stream(value.spliterator(), false).filter(JsonNode::isTextual)
        .map(JsonNode::textValue).filter(label -> !label.isBlank()).toList();
  }

  private record DeskFields(String product, String customers, long loadedAt) {
    String query() {
      return "summary,status,priority,issuetype,project,labels"
          + (product.isEmpty() ? "" : "," + product) + (customers.isEmpty() ? "" : "," + customers);
    }
  }

  public record ReviewIssue(IntakeIssue issue, List<String> comments) {}

  public ReviewIssue reviewIssue(String key) {
    var result = readIssue(key, "summary,status,description,project,reporter,issuetype");
    var fields = result.path("fields");
    var summary = summary(result);
    String id = result.path("id").asText();
    String projectType = fields.path("project").path("projectTypeKey").asText();
    if (id.isBlank() || !key.equals(summary.key())) throw upstreamFailure();
    List<String> comments = new ArrayList<>();
    List<CustomerReply> replies = new ArrayList<>();
    var reporter = actorId(fields.path("reporter"));
    if ("service_desk".equals(projectType)) {
      visitRequestComments(key, entries -> {
        for (var entry : entries) {
          String body = text(entry.path("body"));
          comments.add(body);
          var author = entry.path("author");
          var replyId = entry.path("id").asText();
          if (!reporter.isBlank() && reporter.equals(actorId(author)) && entry.path("public").asBoolean()
              && !replyId.isBlank() && !body.isBlank()) {
            replies.add(new CustomerReply(replyId, author.path("displayName").asText(), body,
                commentTime(entry.path("created").path("iso8601").asText())));
          }
        }
        return false;
      });
    } else {
      forEachPage(endpoint("issue", key, "comment"), "comments",
          entry -> comments.add(text(entry.path("body"))));
    }
    var status = fields.path("status");
    return new ReviewIssue(new IntakeIssue(id, summary, text(fields.path("description")),
        status.path("id").asText(), "done".equals(status.path("statusCategory").path("key").asText()),
        replies.stream().sorted(Comparator.comparing(CustomerReply::created)).toList(), browseUrl(key), projectType),
        List.copyOf(comments));
  }

  public JsonNode customerMessageIssue(String key, String issueId) {
    var issue = readIssue(key, "status,project");
    if (!issueId.equals(issue.path("id").asText())
        || !"service_desk".equals(issue.path("fields").path("project").path("projectTypeKey").asText()))
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, jiraReview("sourceMismatch"));
    return issue.path("fields").path("status");
  }

  public String publicCommentBody(String key, String commentId) {
    if (commentId == null || !commentId.matches("[0-9]{1,20}"))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "شناسه کامنت معتبر نیست.");
    var comment = get(reviewCommentsEndpoint(key).pathSegment(commentId).build().toUri());
    if (!comment.path("public").asBoolean() || !commentId.equals(comment.path("id").asText()))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "کامنت عمومی متناظر پیدا نشد.");
    return comment.path("body").asText();
  }

  public boolean publishCustomerMessage(String key, String body) {
    requireWritable(key, null);
    var posted = client.post().uri(reviewCommentsEndpoint(key).build().toUri())
        .contentType(MediaType.APPLICATION_JSON).body(Map.of("public", true, "body", body))
        .retrieve().body(JsonNode.class);
    return posted != null && posted.path("public").asBoolean() && !posted.path("id").asText().isBlank();
  }

  public void transitionCustomerMessage(String key, String issueId, String target) {
    var status = customerMessageIssue(key, issueId);
    if (matchesStatus(status, target)) return;
    requireWritable(key, issueId);
    var transitions = array(get(endpoint("issue", key, "transitions").build().toUri()), "transitions");
    var available = StreamSupport.stream(transitions.spliterator(), false)
        .filter(row -> matchesStatus(row.path("to"), target))
        .map(row -> row.path("id").asText()).filter(id -> !id.isBlank()).toList();
    if (available.size() != 1) throw upstreamFailure();
    requireWritable(key, issueId);
    client.post().uri(endpoint("issue", key, "transitions").build().toUri())
        .contentType(MediaType.APPLICATION_JSON).body(Map.of("transition", Map.of("id", available.getFirst())))
        .retrieve().toBodilessEntity();
  }

  public static boolean closedCustomerMessageIssue(JsonNode status) {
    return "done".equals(status.path("statusCategory").path("key").asText());
  }

  private static boolean matchesStatus(JsonNode status, String target) {
    return target.equals(status.path("id").asText()) || target.equalsIgnoreCase(status.path("name").asText());
  }

  public List<String> reviewCandidates(String key, List<String> statuses, List<String> terms) {
    return reviewCandidates(key, statuses, terms, "");
  }

  public List<String> developmentReviewCandidates(String key, List<String> statuses, List<String> terms) {
    return reviewCandidates(key, statuses, terms,
        " AND issuetype IN (" + java.util.List.of("Bug", "Improvement", "New Feature", "Feature", "Task").stream()
            .map(AtlassianJiraReader::jqlLiteral).collect(Collectors.joining(",")) + ")");
  }

  public record RecurringSource(String id,String key,String title,String product,String customers,String project) {}

  public List<RecurringSource> recurringSources(int days) {
    if (days<1 || days>365) throw new IllegalArgumentException("Invalid window");
    requireConfigured(); var desk=getDeskFields();
    String scope=settings.jql().replaceFirst("(?is)(?:^|\\s+)order\\s+by\\s+.*$", "").strip();
    String jql=(scope.isEmpty()?"":"("+scope+") AND ")+"created >= -"+days
        +"d AND issuetype IN (\"Support\",\"Bug\") ORDER BY created ASC";
    var result=new ArrayList<RecurringSource>(); String cursor=null; int start=0;
    var visited=new java.util.HashSet<String>();
    do {
      var query=endpoint("search"); if(settings.apiVersion()==3) query.pathSegment("jql");
      query.queryParam("jql","{jql}").queryParam("fields",desk.query()).queryParam("maxResults",100);
      if(settings.apiVersion()==3 && cursor!=null) query.queryParam("nextPageToken","{cursor}");
      if(settings.apiVersion()==2) query.queryParam("startAt",start);
      var page=get(query.encode().buildAndExpand(Map.of("jql",jql,"cursor",cursor==null?"":cursor)).toUri());
      var issues=array(page,"issues");
      for(var item:issues) {
        var summary=deskSummary(summary(item),item.path("fields"),desk);
        String id=item.path("id").asText(); if(id.isBlank()) throw upstreamFailure();
        if(!summary.product().isBlank()) result.add(new RecurringSource(id,summary.key(),summary.title(),
            summary.product(),summary.customers(),summary.project()));
      }
      start+=issues.size();
      cursor=settings.apiVersion()==3 ? page.path("nextPageToken").asText("")
          : start<page.path("total").asInt(start)?Integer.toString(start):"";
      if(!cursor.isBlank() && (!visited.add(cursor) || issues.isEmpty() || start>=500))
        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,"دامنه جست‌وجو بزرگ یا ناقص است؛ JQL را محدود کنید.");
    } while(!cursor.isBlank());
    return List.copyOf(result);
  }

  public String findIssueByLabel(String project,String label) {
    String jql="project = "+jqlLiteral(project)+" AND labels = "+jqlLiteral(label);
    var query=endpoint("search"); if(settings.apiVersion()==3) query.pathSegment("jql");
    var page=get(query.queryParam("jql","{jql}").queryParam("fields","summary").queryParam("maxResults",2)
        .encode().buildAndExpand(jql).toUri());
    var issues=array(page,"issues");
    if(issues.size()>1) throw new ResponseStatusException(HttpStatus.CONFLICT,"چند تسک برای یک پیشنهاد پیدا شد؛ بررسی انسانی لازم است.");
    return issues.isEmpty()?null:issues.get(0).path("key").asText();
  }

  public String createImprovement(String project,String type,String product,List<String> keys,String label) {
    if(!project.matches("[A-Z][A-Z0-9_]{0,62}") || type.isBlank() || type.length()>80)
      throw new IllegalArgumentException("پروژه یا نوع تسک معتبر نیست.");
    String description="پیشنهاد بررسی گزارش‌های پرتکرار؛ علت مشترک قطعی اعلام نشده است.\nمنابع: "+String.join("، ",keys);
    Object body=settings.apiVersion()==3 ? Map.of("type","doc","version",1,"content",List.of(
        Map.of("type","paragraph","content",List.of(Map.of("type","text","text",description))))) : description;
    var response=client.post().uri(endpoint("issue").build().toUri()).contentType(MediaType.APPLICATION_JSON)
        .body(Map.of("fields",Map.of("project",Map.of("key",project),"issuetype",Map.of("name",type),
            "summary",("پیشنهاد بررسی تکرار مسئله در محصول "+product.substring(0,Math.min(180,product.length()))),
            "description",body,"labels",List.of(label))))
        .retrieve().body(JsonNode.class);
    if(response==null || !validKey(response.path("key").asText())) throw upstreamFailure();
    return response.path("key").asText();
  }

  public boolean hasRelatesTo(String source, String target) {
    var issue = readIssue(source, "issuelinks");
    for (var link : issue.path("fields").path("issuelinks")) {
      var type=link.path("type");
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
    requireWritable(source, sourceId);
    readIssue(target, "status"); // Verify the connected account can actually read the target.
    var types=array(get(endpoint("issueLinkType").build().toUri()), "issueLinkTypes");
    var matches=StreamSupport.stream(types.spliterator(), false)
        .filter(type -> "relates to".equalsIgnoreCase(type.path("outward").asText())
            && "relates to".equalsIgnoreCase(type.path("inward").asText())).toList();
    if (matches.size()!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,
        "نوع رابطه relates to باید در Jira به‌صورت یکتا تعریف شده باشد.");
    requireWritable(source, sourceId);
    client.post().uri(endpoint("issueLink").build().toUri()).contentType(MediaType.APPLICATION_JSON)
        .body(Map.of("type",Map.of("id",matches.getFirst().path("id").asText()),
            "inwardIssue",Map.of("key",source),"outwardIssue",Map.of("key",target)))
        .retrieve().toBodilessEntity();
  }

  public List<String> supportReviewCandidates(String key, List<String> statuses, List<String> terms) {
    return reviewCandidates(key, statuses, terms, " AND issuetype = " + jqlLiteral("Support"));
  }

  private List<String> reviewCandidates(String key, List<String> statuses, List<String> terms, String typeFilter) {
    if (!validKey(key) || statuses.isEmpty() || terms.isEmpty()) return List.of();
    String allowed = statuses.stream().map(AtlassianJiraReader::jqlLiteral).collect(Collectors.joining(", "));
    String textFilter = terms.stream().map(term -> "text ~ " + jqlLiteral(term)).collect(Collectors.joining(" OR "));
    String jql = "key != " + jqlLiteral(key) + " AND status IN (" + allowed + ")" + typeFilter + " AND (" + textFilter
        + ") ORDER BY updated DESC";
    var uri = endpoint("search", "jql").queryParam("jql", "{jql}").queryParam("fields", "summary")
        .queryParam("maxResults", 8).encode().buildAndExpand(jql).toUri();
    return StreamSupport.stream(array(get(uri), "issues").spliterator(), false)
        .map(row -> row.path("key").asText()).filter(AtlassianJiraReader::validKey)
        .filter(candidate -> !key.equals(candidate)).distinct().limit(8).toList();
  }

  private static String jqlLiteral(String value) {
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  public void requireClosedForReview(String key,String expectedId) {
    var issue=readIssue(key,"status,project");
    if(!expectedId.equals(issue.path("id").asText())
        || !closedCustomerMessageIssue(issue.path("fields").path("status"))
        || !"service_desk".equals(issue.path("fields").path("project").path("projectTypeKey").asText()))
      throw new ResponseStatusException(HttpStatus.CONFLICT,"ثبت نتیجهٔ داخلی فقط برای درخواست بسته‌شدهٔ متناظر در JSM مجاز است.");
  }

  public void publishClosureNote(String key,String expectedId,String marker,String note) {
    publishInternalNote(key,marker,note,true,expectedId);
  }

  public void publishReviewNote(String key, String marker, String note) {
    publishInternalNote(key,marker,note,false,null);
  }

  public boolean hasInternalNote(String key,String marker) {
    return visitRequestComments(key, entries -> {
      for (var entry : entries) {
        if (entry.path("public").isBoolean() && !entry.path("public").asBoolean()
            && entry.path("body").asText().startsWith(marker + "\n")) return true;
      }
      return false;
    });
  }

  private void publishInternalNote(String key,String marker,String note,boolean closure,String expectedId) {
    if (hasInternalNote(key,marker)) return;
    try {
      if (closure) requireClosedForReview(key,expectedId); else requireWritable(key, null);
      var posted = client.post().uri(reviewCommentsEndpoint(key).build().toUri())
          .contentType(MediaType.APPLICATION_JSON).body(Map.of("public", false, "body", marker + "\n" + note))
          .retrieve().body(JsonNode.class);
      if (posted != null && posted.path("public").isBoolean() && !posted.path("public").asBoolean()
          && !posted.path("id").asText().isBlank()) return;
    } catch (RestClientException failure) {
      if (failure instanceof RestClientResponseException rejected && rejected.getStatusCode().is4xxClientError()
          && rejected.getStatusCode().value()!=408)
        throw new ResponseStatusException(rejected.getStatusCode(), jiraReview("publishFailed"));
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, jiraReview("publishFailed"));
    }
    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, jiraReview("publishFailed"));
  }

  private boolean visitRequestComments(String key, java.util.function.Predicate<JsonNode> visit) {
    int start = 0;
    while (true) {
      var uri = reviewCommentsEndpoint(key).queryParam("public", true).queryParam("internal", true)
          .queryParam("start", start).queryParam("limit", 100).build().toUri();
      var page = get(uri);
      var values = array(page, "values");
      if (page.path("start").asInt(start) != start) throw upstreamFailure();
      if (visit.test(values)) return true;
      if (page.path("isLastPage").asBoolean()) return false;
      if (values.isEmpty()) throw upstreamFailure();
      start += values.size();
    }
  }

  private UriComponentsBuilder reviewCommentsEndpoint(String key) {
    if (!validKey(key)) throw new IllegalArgumentException(jiraDesk("invalidKey"));
    return UriComponentsBuilder.fromUri(apiBase).pathSegment("rest", "servicedeskapi", "request", key, "comment");
  }

  @Override
  public Issue read(String key) {
    var result = readIssue(key, "summary,status,description,issuetype");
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
    return readForIntake(key, false);
  }

  @Override
  public IntakeIssue readForIntake(String key, boolean includeNotificationFields) {
    DeskFields desk = null;
    if (includeNotificationFields) {
      try {
        desk = getDeskFields();
      } catch (ResponseStatusException ignored) {
        // Optional notification metadata can be picked up on a subsequent intake poll.
      }
    }
    var issue = readIssue(key, desk == null ? "summary,status,description,reporter,project,priority"
        : desk.query() + ",description,reporter,created");
    var fields = issue.path("fields");
    var status = fields.path("status");
    var reporter = actorId(fields.path("reporter"));
    var projectType = fields.path("project").path("projectTypeKey").asText();
    var issueId = issue.path("id").asText();
    if (issueId.isBlank()) throw upstreamFailure();
    boolean closed = "done".equals(status.path("statusCategory").path("key").asText());
    var replies = reporter.isBlank() ? List.<CustomerReply>of() : customerReplies(key, reporter, projectType);
    var summary = summary(issue);
    if (desk != null) summary = deskSummary(summary, fields, desk);
    String created = fields.path("created").asText();
    Instant createdAt = Instant.EPOCH;
    if (!created.isBlank()) {
      try {
        createdAt = commentTime(created);
      } catch (ResponseStatusException ignored) {
        // A missing or unreadable creation date excludes the ticket from notification.
      }
    }
    return new IntakeIssue(issueId, summary, text(fields.path("description")),
        status.path("id").asText(), closed, replies, browseUrl(summary.key()), projectType, createdAt);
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
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, jiraDesk("accessFailed"), e);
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
    var status = fields.path("status");
    return new Summary(key, fields.path("summary").asText(), status.path("name").asText(),
        "", display(fields.path("priority")), display(fields.path("issuetype")), "", "", List.of(), null, closedCustomerMessageIssue(status));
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
