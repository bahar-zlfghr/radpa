package ir.riton.radpa.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:sqlite::memory:",
    "radpa.auth.mode=local",
    "radpa.auth.operator.username=operator",
    "radpa.auth.operator.password=fixture-operator-password",
    "radpa.jira.intake-enabled=false"
})
class JiraReviewSessionCookieTest {
  @LocalServerPort int port;

  @Test
  void loginCookieCanReturnOnAnOAuthNavigation() throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/session/login"))
        .header("Content-Type", "application/json")
        .header("X-Radpa-Client", "mvp")
        .POST(HttpRequest.BodyPublishers.ofString("""
            {"username":"operator","password":"fixture-operator-password"}
            """))
        .build();
    try (var client = HttpClient.newHttpClient()) {
      var response = client.send(request, HttpResponse.BodyHandlers.discarding());
      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(response.headers().allValues("Set-Cookie")).anySatisfy(cookie ->
          assertThat(cookie).startsWith("JSESSIONID=").contains("HttpOnly", "SameSite=Lax"));
    }
  }
}
