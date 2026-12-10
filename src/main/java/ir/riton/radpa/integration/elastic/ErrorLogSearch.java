package ir.riton.radpa.integration.elastic;

import static ir.riton.radpa.application.evidence.EvidenceCapturePorts.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** Elasticsearch adapter for the application evidence-search port. */
@Component
public final class ErrorLogSearch implements EvidenceSource {
  private final RestClient client;
  private final String logsIndex;
  private final String tracesIndex;
  private final String metricsIndex;

  @Autowired
  public ErrorLogSearch(
      @Value("${radpa.elastic.url:}") String url,
      @Value("${radpa.elastic.api-key:}") String apiKey,
      @Value("${radpa.elastic.logs-index:${radpa.elastic.index:logs-*}}") String logsIndex,
      @Value("${radpa.elastic.traces-index:}") String tracesIndex,
      @Value("${radpa.elastic.metrics-index:}") String metricsIndex) {
    var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(3)).build());
    factory.setReadTimeout(Duration.ofSeconds(8));
    this.client = url.isBlank() ? null : RestClient.builder().baseUrl(url).requestFactory(factory)
        .defaultHeaders(headers -> {
          if (!apiKey.isBlank()) headers.set("Authorization", "ApiKey " + apiKey.strip());
        }).build();
    this.logsIndex = index(logsIndex);
    this.tracesIndex = optionalIndex(tracesIndex);
    this.metricsIndex = optionalIndex(metricsIndex);
  }

  /** Compatibility constructor for focused adapter tests. */
  public ErrorLogSearch(String url, String index) {
    this(url, "", index, "", "");
  }

  public boolean configured() {
    return client != null;
  }

  public String summarize(String requestId) {
    if (client == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "نشانی Elasticsearch تنظیم نشده است.");
    }
    var query = Map.of(
        "size", 3,
        "_source", List.of("@timestamp", "service", "error", "message"),
        "sort", List.of(Map.of("@timestamp", "asc")),
        "query", Map.of("bool", Map.of("filter", List.of(
            Map.of("bool", Map.of("should", List.of(
                Map.of("term", Map.of("http.request.id", requestId)),
                Map.of("term", Map.of("request.id", requestId)),
                Map.of("term", Map.of("requestID", requestId))), "minimum_should_match", 1)),
            Map.of("term", Map.of("log.level", "error"))))));
    try {
      var result = client.post().uri("/{index}/_search?allow_partial_search_results=false", logsIndex)
          .body(query).retrieve().body(JsonNode.class);
      if (result == null || result.path("timed_out").asBoolean()
          || !result.path("hits").path("hits").isArray()) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "جست‌وجوی لاگ کامل نشد.");
      }
      var excerpts = new ArrayList<String>();
      for (JsonNode hit : result.path("hits").path("hits")) {
        var source = hit.path("_source");
        var error = source.path("error");
        String summary = first(error.path("summary"), error.path("message"),
            source.path("message"), 500);
        if (!summary.isBlank()) {
          excerpts.add(String.join(" | ", excerpt(source.path("@timestamp"), 64),
              excerpt(source.path("service").path("name"), 100),
              excerpt(error.path("type"), 120), summary));
        }
      }
      if (excerpts.isEmpty()) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "برای این Request ID خلاصهٔ خطای قابل ثبت پیدا نشد.");
      }
      return String.join("\n", excerpts);
    } catch (RestClientException failure) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "ارتباط با Elasticsearch یا جست‌وجوی لاگ ناموفق بود.");
    }
  }

  @Override
  public EvidenceSnapshot search(EvidenceCriteria criteria) {
    if (client == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "نشانی Elasticsearch تنظیم نشده است.");
    }
    Instant to = criteria.occurredAt() == null ? Instant.now() : criteria.occurredAt().plusSeconds(criteria.windowMinutes() * 60);
    Instant from = criteria.occurredAt() == null ? to.minusSeconds(criteria.windowMinutes() * 120)
        : criteria.occurredAt().minusSeconds(criteria.windowMinutes() * 60);
    var filters = filters(criteria, from, to);
    var logs = search(logsIndex, filters);
    rejectAmbiguousFallback(criteria, logs);

    var traces = tracesIndex == null ? List.<EvidenceItem>of() : search(tracesIndex, filters);
    rejectAmbiguousFallback(criteria, traces);
    var metricContext = metricContext(criteria, logs, traces);
    List<EvidenceItem> metrics = List.of();
    if (metricsIndex != null && metricContext != null) {
      Instant metricTo = metricContext.occurredAt().plusSeconds(criteria.windowMinutes() * 60);
      Instant metricFrom = metricContext.occurredAt().minusSeconds(criteria.windowMinutes() * 60);
      metrics = search(metricsIndex, filters(metricContext, metricFrom, metricTo));
    }
    if (criteria.hasCorrelationId()) {
      var observations = new ArrayList<EvidenceItem>();
      observations.addAll(logs);
      observations.addAll(traces);
      observations.addAll(metrics);
      var observedTimes = observations.stream().map(EvidenceItem::timestamp)
          .filter(value -> value != null && !value.isBlank())
          .map(value -> {
            try { return Instant.parse(value); }
            catch (RuntimeException ignored) { return null; }
          }).filter(java.util.Objects::nonNull).toList();
      if (!observedTimes.isEmpty()) {
        from = observedTimes.stream().min(Instant::compareTo).orElse(from);
        to = observedTimes.stream().max(Instant::compareTo).orElse(to);
      }
    }
    return new EvidenceSnapshot(logs, traces, metrics, from, to, !criteria.hasCorrelationId());
  }

  private List<EvidenceItem> search(String index, List<Map<String, Object>> filters) {
    var body = Map.of(
        "size", 10000,
        "track_total_hits", true,
        "sort", List.of(Map.of("@timestamp", "asc")),
        "query", Map.of("bool", Map.of("filter", filters)));
    try {
      var result = client.post().uri("/{index}/_search?allow_partial_search_results=false", index)
          .body(body).retrieve().body(JsonNode.class);
      var hits = result == null ? null : result.path("hits").path("hits");
      if (result == null || result.path("timed_out").asBoolean() || !hits.isArray()
          || result.path("_shards").path("failed").asInt() > 0) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "جست‌وجوی شواهد کامل نشد.");
      }
      long total = result.path("hits").path("total").isNumber()
          ? result.path("hits").path("total").asLong()
          : result.path("hits").path("total").path("value").asLong(-1);
      if (total < 0 || total != hits.size()) {
        throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
            "تعداد رخدادهای منطبق از سقف یک برداشت کامل بیشتر است؛ خروجی ناقص منتشر نشد.");
      }
      var summaries = new ArrayList<EvidenceItem>();
      for (JsonNode hit : hits) {
        var sourceNode = hit.path("_source");
        String correlation = first(sourceNode.path("trace").path("id"),
            sourceNode.path("request").path("id"), sourceNode.path("http").path("request").path("id"),
            sourceNode.path("requestID"), 120);
        summaries.add(new EvidenceItem(text(sourceNode.path("@timestamp"), 64),
            text(sourceNode.path("service").path("name"), 80),
            text(sourceNode.path("service").path("environment"), 80),
            first(sourceNode.path("log").path("level"), sourceNode.path("event").path("outcome"), 30),
            text(sourceNode.path("error").path("type"), 120),
            first(sourceNode.path("error").path("summary"), sourceNode.path("error").path("message"),
                sourceNode.path("message"), 600),
            text(sourceNode.path("error").path("stack_trace"), Integer.MAX_VALUE), correlation,
            first(sourceNode.path("transaction").path("name"), sourceNode.path("span").path("name"), 120),
            first(sourceNode.path("transaction").path("duration").path("us"),
                sourceNode.path("span").path("duration").path("us"), 40),
            text(sourceNode.path("event").path("outcome"), Integer.MAX_VALUE), metricFields(sourceNode),
            safeJson(sourceNode)));
      }
      return List.copyOf(summaries);
    } catch (RestClientException failure) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
          "ارتباط با Elasticsearch یا جست‌وجوی شواهد ناموفق بود.");
    }
  }

  private static List<Map<String, Object>> filters(EvidenceCriteria criteria, Instant from, Instant to) {
    var filters = new ArrayList<Map<String, Object>>();
    if (criteria.hasCorrelationId()) {
      var correlationIds = new ArrayList<Map<String, Object>>();
      var identifiers = new LinkedHashSet<String>();
      if (criteria.requestId() != null) identifiers.add(criteria.requestId());
      if (criteria.traceId() != null) identifiers.add(criteria.traceId());
      // Jira labels are inconsistent: reqId values in Discover exports may be stored under trace.id.
      // Search exact values across the allowlisted correlation fields instead of trusting the label.
      for (String identifier : identifiers) {
        for (String field : List.of("request.id", "http.request.id", "requestID", "trace.id")) {
          correlationIds.add(Map.of("term", Map.of(field, identifier)));
        }
      }
      filters.add(Map.of("bool", Map.of("should", correlationIds, "minimum_should_match", 1)));
    } else {
      filters.add(Map.of("term", Map.of("service.name", criteria.service())));
      filters.add(Map.of("term", Map.of("service.environment", criteria.environment())));
      filters.add(Map.of("range", Map.of("@timestamp", Map.of("gte", from.toString(), "lte", to.toString()))));
    }
    return List.copyOf(filters);
  }

  private static EvidenceCriteria metricContext(EvidenceCriteria criteria,
      List<EvidenceItem> logs, List<EvidenceItem> traces) {
    String service = firstNonBlank(criteria.service(), firstValue(logs, EvidenceItem::service),
        firstValue(traces, EvidenceItem::service));
    String environment = firstNonBlank(criteria.environment(), firstValue(logs, EvidenceItem::environment),
        firstValue(traces, EvidenceItem::environment));
    Instant eventTime = criteria.occurredAt();
    if (eventTime == null) eventTime = firstInstant(logs, traces);
    if (service == null || environment == null || eventTime == null) return null;
    return new EvidenceCriteria(null, null, service, environment, eventTime, criteria.windowMinutes());
  }

  private static String firstValue(List<EvidenceItem> items,
      java.util.function.Function<EvidenceItem, String> field) {
    return items.stream().map(field).filter(value -> value != null && !value.isBlank())
        .findFirst().orElse(null);
  }

  private static String firstNonBlank(String... values) {
    for (String value : values) if (value != null && !value.isBlank()) return value;
    return null;
  }

  private static Instant firstInstant(List<EvidenceItem> first, List<EvidenceItem> second) {
    Instant parsed = firstInstant(first);
    return parsed == null ? firstInstant(second) : parsed;
  }

  private static Instant firstInstant(List<EvidenceItem> items) {
    for (EvidenceItem item : items) {
      if (item.timestamp() == null || item.timestamp().isBlank()) continue;
      try {
        return Instant.parse(item.timestamp());
      } catch (RuntimeException ignored) {
        // Ignore timestamps that do not match ISO-8601 and try the next observation.
      }
    }
    return null;
  }

  private static void rejectAmbiguousFallback(EvidenceCriteria criteria, List<EvidenceItem> logs) {
    if (criteria.hasCorrelationId()) return;
    var correlations = new LinkedHashSet<String>();
    boolean uncorrelated = false;
    for (EvidenceItem item : logs) {
      // Fallback searches are accepted only when the matching time window points to one transaction.
      if (item.correlationId() != null && !item.correlationId().isBlank()) {
        correlations.add(item.correlationId());
      } else uncorrelated = true;
    }
    if (correlations.size() > 1 || (uncorrelated && logs.size() > 1)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,
          "بازهٔ سرویس و محیط چند رخداد دارد؛ تطبیق مبهم است و کامنت ثبت نشد.");
    }
  }

  private static Map<String, String> metricFields(JsonNode source) {
    var values = new java.util.LinkedHashMap<String, String>();
    var samples = source.path("metricset").path("samples");
    put(values, "cpu", first(source.path("system").path("cpu").path("total").path("pct"),
        sample(samples, "system.cpu.total.pct"), 30));
    put(values, "cpuNorm", text(source.path("system").path("cpu").path("total").path("norm").path("pct"), 30));
    put(values, "memoryBytes", first(source.path("system").path("memory").path("actual").path("used").path("bytes"),
        sample(samples, "system.memory.actual.used.bytes"), 30));
    put(values, "memoryPct", text(source.path("system").path("memory").path("actual").path("used").path("pct"), 30));
    put(values, "heapUsed", first(source.path("jvm").path("memory").path("heap").path("used"),
        sample(samples, "jvm.memory.heap.used"), 30));
    put(values, "heapMax", text(source.path("jvm").path("memory").path("heap").path("max"), 30));
    put(values, "gcCount", text(source.path("jvm").path("gc").path("collection").path("count"), 30));
    return java.util.Collections.unmodifiableMap(values);
  }

  private static JsonNode sample(JsonNode samples, String name) {
    JsonNode value = samples.path(name).path("value");
    if (!value.isMissingNode()) return value;
    JsonNode nested = samples;
    for (String part : name.split("\\.")) nested = nested.path(part);
    return nested.path("value");
  }

  private static String first(JsonNode a, JsonNode b, int limit) {
    String value = text(a, limit);
    return value.isBlank() ? text(b, limit) : value;
  }

  private static String first(JsonNode a, JsonNode b, JsonNode c, int limit) {
    String value = first(a, b, limit);
    return value.isBlank() ? text(c, limit) : value;
  }

  private static String first(JsonNode a, JsonNode b, JsonNode c, JsonNode d, int limit) {
    String value = first(a, b, c, limit);
    return value.isBlank() ? text(d, limit) : value;
  }

  private static String text(JsonNode node, int limit) {
    if (node.isContainerNode()) {
      var out = new ArrayList<String>();
      node.forEach(child -> {
        String value = text(child, limit);
        if (!value.isBlank()) out.add(value);
      });
      return String.join(" ", out);
    }
    return redact(node.asText("").replaceAll("[\\p{Cntrl}]+", " ").strip(), Integer.MAX_VALUE);
  }

  private static String excerpt(JsonNode field, int limit) {
    String value = field.asText("").replaceAll("[\\p{Cntrl}]+", " ").strip();
    return value.substring(0, Math.min(value.length(), limit));
  }

  private static String safeJson(JsonNode source) {
    JsonNode safe = source.deepCopy();
    redactTree(safe);
    return safe.toString();
  }

  private static void redactTree(JsonNode node) {
    if (node.isObject()) {
      var fields = node.fields();
      var secretFields = new java.util.ArrayList<String>();
      while (fields.hasNext()) {
        var field = fields.next();
        if (field.getKey().matches("(?i).*(password|passwd|secret|token|authorization|api[_-]?key|credential).*")) {
          secretFields.add(field.getKey());
        } else if (field.getValue().isTextual()) {
          ((com.fasterxml.jackson.databind.node.ObjectNode) node).put(field.getKey(),
              redact(field.getValue().asText(), Integer.MAX_VALUE));
        } else redactTree(field.getValue());
      }
      var object = (com.fasterxml.jackson.databind.node.ObjectNode) node;
      secretFields.forEach(key -> object.put(key, "[REDACTED]"));
    } else if (node.isArray()) {
      var array = (com.fasterxml.jackson.databind.node.ArrayNode) node;
      for (int i = 0; i < array.size(); i++) {
        JsonNode value = array.get(i);
        if (value.isTextual()) array.set(i, com.fasterxml.jackson.databind.node.TextNode.valueOf(
            redact(value.asText(), Integer.MAX_VALUE)));
        else redactTree(value);
      }
    }
  }

  private static String redact(String value, int limit) {
    String clean = value
        .replaceAll("(?i)\\b(bearer)\\s+[A-Za-z0-9._~+/-]+=*", "$1 [REDACTED]")
        .replaceAll("(?i)(password|passwd|token|secret|authorization|api[_-]?key)[\\\"']?\\s*[:=]\\s*[\\\"']?[^\\s,;\\\"']+",
            "$1=[REDACTED]")
        .replaceAll("\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\b", "[TOKEN]")
        .replaceAll("(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", "[EMAIL]")
        .replaceAll("\\b(?:\\d[ -]*?){13,19}\\b", "[LONG-NUMBER]");
    return clean.substring(0, Math.min(clean.length(), limit));
  }

  private static void put(Map<String, String> values, String name, String value) {
    if (!value.isBlank()) values.put(name, value);
  }

  private static String index(String value) {
    String normalized = optionalIndex(value);
    if (normalized == null) throw new IllegalArgumentException("Elasticsearch logs index must be configured.");
    return normalized;
  }

  private static String optionalIndex(String value) {
    if (value == null || value.isBlank()) return null;
    String normalized = value.strip();
    if (!normalized.matches("[A-Za-z0-9._,*-]{1,128}")) {
      throw new IllegalArgumentException("Invalid Elasticsearch index pattern.");
    }
    return normalized;
  }
}
