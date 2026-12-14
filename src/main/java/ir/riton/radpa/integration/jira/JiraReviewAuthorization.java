package ir.riton.radpa.integration.jira;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraReview;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

@Component
public final class JiraReviewAuthorization {
  private static final String SCOPES = "read:jira-work write:jira-work read:servicedesk-request write:servicedesk-request";
  private final String clientId, clientSecret, callback, site, cloudId;
  private final RestClient http;
  @Value("${RADPA_SOFTWARE_COMMENT_ROLE:Administrator}")
  private String softwareCommentRole = "Administrator";
  @org.springframework.beans.factory.annotation.Autowired private JiraWriteGuard writeGuard;

  public JiraReviewAuthorization(
      @Value("${radpa.jira.review.client-id:}") String clientId,
      @Value("${radpa.jira.review.client-secret:}") String clientSecret,
      @Value("${radpa.jira.review.callback:}") String callback,
      @Value("${radpa.jira.base-url:}") String site,
      @Value("${radpa.jira.review.cloud-id:}") String cloudId) {
    this.clientId = clientId;
    this.clientSecret = clientSecret;
    this.callback = callback;
    this.site = site.strip().replaceAll("/+$", "");
    this.cloudId = cloudId;
    var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build());
    factory.setReadTimeout(Duration.ofSeconds(12));
    http = RestClient.builder().requestFactory(factory).build();
  }

  public boolean configured() {
    return !clientId.isBlank() && !clientSecret.isBlank()
        && validCallback() && site.startsWith("https://")
        && cloudId.matches("(?i)[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
  }

  private boolean validCallback() {
    try {
      URI uri = URI.create(callback);
      if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
          || uri.getRawFragment() != null || !"/jira-review/callback".equals(uri.getPath())) return false;
      return "https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())
          && ("localhost".equalsIgnoreCase(uri.getHost()) || "127.0.0.1".equals(uri.getHost()));
    } catch (IllegalArgumentException invalid) {
      return false;
    }
  }

  public URI authorize(String state) {
    return UriComponentsBuilder.fromUriString("https://auth.atlassian.com/authorize")
        .queryParam("audience", "api.atlassian.com").queryParam("client_id", "{client}")
        .queryParam("scope", "{scope}").queryParam("redirect_uri", "{callback}")
        .queryParam("state", "{state}").queryParam("response_type", "code").queryParam("prompt", "consent")
        .encode().buildAndExpand(clientId, SCOPES, callback, state).toUri();
  }

  public Grant exchange(String code) {
    try {
      var token = http.post().uri("https://auth.atlassian.com/oauth/token")
          .body(Map.of("grant_type", "authorization_code", "client_id", clientId, "client_secret", clientSecret,
              "redirect_uri", callback, "code", code)).retrieve().body(JsonNode.class);
      if (token == null) throw unavailable();
      String value = token.path("access_token").asText();
      long lifetime = token.path("expires_in").asLong();
      if (value.isBlank() || lifetime <= 30) throw unavailable();
      var sites = http.get().uri("https://api.atlassian.com/oauth/token/accessible-resources")
          .headers(h -> h.setBearerAuth(value)).retrieve().body(JsonNode.class);
      if (sites != null && sites.isArray()) {
        for (var resource : sites) {
          if (cloudId.equals(resource.path("id").asText())
              && site.equalsIgnoreCase(resource.path("url").asText().replaceAll("/+$", ""))) {
            return new Grant(value, Instant.now().plusSeconds(lifetime - 30));
          }
        }
      }
    } catch (RestClientException failure) {
      throw unavailable();
    }
    throw unavailable();
  }

  public AtlassianJiraReader reader(Grant grant) {
    var reader = new AtlassianJiraReader(new JiraProperties("atlassian", "https://api.atlassian.com/ex/jira/" + cloudId,
        site, 3, "ORDER BY updated DESC", "bearer", "", grant.accessToken()));
    if (writeGuard != null) reader.setWriteGuard(writeGuard);
    reader.setSoftwareCommentRole(softwareCommentRole);
    return reader;
  }

  public record Grant(String accessToken, Instant expiresAt) {
    public boolean active() { return expiresAt.isAfter(Instant.now()); }
    @Override public String toString() { return "JiraReviewGrant[expiresAt=" + expiresAt + "]"; }
  }

  private static ResponseStatusException unavailable() {
    return new ResponseStatusException(HttpStatus.BAD_GATEWAY, jiraReview("connectionFailed"));
  }
}
