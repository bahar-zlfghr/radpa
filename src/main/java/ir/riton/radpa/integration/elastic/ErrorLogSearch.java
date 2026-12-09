package ir.riton.radpa.integration.elastic;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Component
public final class ErrorLogSearch {
  private final RestClient client;
  private final String index;

  public ErrorLogSearch(@Value("${radpa.elastic.url}") String url,
      @Value("${radpa.elastic.index}") String index) {
    var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(3)).build());
    factory.setReadTimeout(Duration.ofSeconds(5));
    this.client = url.isBlank() ? null : RestClient.builder().baseUrl(url).requestFactory(factory).build();
    this.index = index;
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
        "_source", List.of("@timestamp", "service", "error"),
        "sort", List.of(Map.of("@timestamp", "asc")),
        "query", Map.of("bool", Map.of("filter", List.of(
            Map.of("term", Map.of("requestID", requestId)),
            Map.of("term", Map.of("log.level", "error"))))));
    try {
      var result = client.post().uri("/{index}/_search?allow_partial_search_results=false", index)
          .body(query).retrieve().body(JsonNode.class);
      if (result == null || result.path("timed_out").asBoolean()
          || !result.path("hits").path("hits").isArray()) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "جست‌وجوی لاگ کامل نشد.");
      }
      var excerpts = new ArrayList<String>();
      for (JsonNode hit : result.path("hits").path("hits")) {
        var source = hit.path("_source");
        var error = source.path("error");
        String summary = excerpt(error.path("summary"), 500);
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

  private static String excerpt(JsonNode field, int limit) {
    String value = field.asText("").replaceAll("[\\p{Cntrl}]+", " ").strip();
    return value.substring(0, Math.min(value.length(), limit));
  }
}
