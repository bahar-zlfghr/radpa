package ir.riton.radpa.integration.jira;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("radpa.jira")
record JiraProperties(String provider, String baseUrl, String browseUrl, int apiVersion, String jql,
                      String authMode, String username, String token) {
  @Override
  public String toString() {
    return "JiraProperties[provider=" + provider + ", apiVersion=" + apiVersion + "]";
  }
}
