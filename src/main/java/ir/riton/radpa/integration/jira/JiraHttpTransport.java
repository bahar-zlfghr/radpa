package ir.riton.radpa.integration.jira;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraDesk;
import static ir.riton.radpa.integration.jira.JiraResponses.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

/** Authentication, request timeouts, URI construction and upstream read-error mapping. */
final class JiraHttpTransport {
  private static final JdkClientHttpRequestFactory REQUESTS = requestFactory();
  private final JiraProperties settings;
  private final URI base;
  private final RestClient client;

  JiraHttpTransport(JiraProperties settings, URI base) {
    this.settings = settings;
    this.base = base;
    var builder =
        RestClient.builder()
            .requestFactory(REQUESTS)
            .defaultHeaders(
                headers -> {
                  headers.setAccept(List.of(MediaType.APPLICATION_JSON));
                  switch (settings.authMode()) {
                    case "basic" -> headers.setBasicAuth(settings.username(), settings.token());
                    case "bearer" -> headers.setBearerAuth(settings.token());
                    case "none" -> {}
                    default ->
                        throw new IllegalArgumentException("Unsupported Jira authentication mode.");
                  }
                });
    client = builder.build();
  }

  private static JdkClientHttpRequestFactory requestFactory() {
    var factory =
        new JdkClientHttpRequestFactory(
            HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build());
    factory.setReadTimeout(Duration.ofSeconds(8));
    return factory;
  }

  RestClient client() {
    return client;
  }

  int apiVersion() {
    return settings.apiVersion();
  }

  UriComponentsBuilder endpoint(String... path) {
    return UriComponentsBuilder.fromUri(base)
        .pathSegment("rest", "api", Integer.toString(settings.apiVersion()))
        .pathSegment(path);
  }

  JsonNode readIssue(String key, String fields) {
    if (!validKey(key)) throw new IllegalArgumentException(jiraDesk("invalidKey"));
    return get(endpoint("issue", key).queryParam("fields", fields).build().toUri());
  }

  JsonNode get(URI uri) {
    var result = getJson(uri);
    if (!result.isObject()) throw upstreamFailure();
    return result;
  }

  JsonNode getJson(URI uri) {
    return readJson(() -> client.get().uri(uri).retrieve().body(JsonNode.class));
  }

  /** POST is a read-only Jira search: keeps multi-term Persian JQL out of URL size limits. */
  JsonNode search(java.util.Map<String, Object> request) {
    var uri = settings.apiVersion() == 3 ? endpoint("search", "jql") : endpoint("search");
    var result = readJson(() -> client.post().uri(uri.build().toUri())
        .contentType(MediaType.APPLICATION_JSON).body(request).retrieve().body(JsonNode.class));
    if (!result.isObject()) throw upstreamFailure();
    return result;
  }

  private JsonNode readJson(java.util.function.Supplier<JsonNode> request) {
    try {
      var result = request.get();
      if (result != null) return result;
    } catch (RestClientResponseException e) {
      int status = e.getStatusCode().value();
      if (status == 404)
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, jiraDesk("notFound"));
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
}
