package ir.riton.radpa.configuration;

import java.net.URI;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Legacy environment keys bind here; secrets are never included in toString or errors. */
@ConfigurationProperties("radpa.jira")
public record JiraProcessingProperties(
    @DefaultValue("atlassian") String provider,
    @DefaultValue("") String baseUrl,
    @DefaultValue("") String jql,
    @DefaultValue("basic") String authMode,
    @DefaultValue("") String username,
    @DefaultValue("") String token,
    @DefaultValue("false") boolean webhookEnabled,
    @DefaultValue("") String webhookSecret,
    @DefaultValue("false") boolean intakeEnabled,
    @DefaultValue("10000") long intakeDelayMs,
    @DefaultValue("false") boolean automationEnabled,
    @DefaultValue("") String automationUsername,
    @DefaultValue("") String supportStatus,
    @DefaultValue("false") boolean logAutomatic,
    @DefaultValue List<String> intakeHumanStatusIds,
    @DefaultValue("Highest") List<String> urgentPriorities,
    @DefaultValue Review review) {
  public record Review(
      @DefaultValue("منتظر تأیید کارشناس لایه یک پشتیبانی") String acknowledgementStatus,
      @DefaultValue("منتظر مشتری") String clarificationStatus) {}

  public JiraProcessingProperties {
    intakeHumanStatusIds =
        intakeHumanStatusIds == null
            ? List.of()
            : intakeHumanStatusIds.stream().filter(s -> !s.isBlank()).map(String::strip).toList();
    urgentPriorities = urgentPriorities == null ? List.of() : List.copyOf(urgentPriorities);
    if (intakeDelayMs < 1000)
      throw new IllegalArgumentException("Jira intake delay must be at least 1000 ms");
    if (webhookEnabled && webhookSecret.length() < 32)
      throw new IllegalArgumentException(
          "Enabled Jira webhook requires a secret of at least 32 characters");
    if (intakeEnabled || webhookEnabled || automationEnabled || logAutomatic) {
      URI uri;
      try {
        uri = URI.create(baseUrl);
      } catch (RuntimeException invalid) {
        throw new IllegalArgumentException("Enabled Jira processing requires a valid base URL");
      }
      boolean loopback =
          List.of("localhost", "127.0.0.1", "[::1]")
              .contains(uri.getHost() == null ? "" : uri.getHost());
      if (uri.getHost() == null
          || uri.getRawUserInfo() != null
          || uri.getRawQuery() != null
          || uri.getRawFragment() != null
          || !("https".equalsIgnoreCase(uri.getScheme())
              || "http".equalsIgnoreCase(uri.getScheme()) && loopback && "none".equals(authMode)))
        throw new IllegalArgumentException(
            "Enabled Jira processing requires HTTPS (anonymous loopback HTTP is allowed for"
                + " isolated tests)");
      if (jql.isBlank())
        throw new IllegalArgumentException("Enabled Jira processing requires a scoped JQL");
      if (!List.of("basic", "bearer", "none").contains(authMode))
        throw new IllegalArgumentException("Unsupported Jira authentication mode");
      if ("none".equals(authMode) && !loopback)
        throw new IllegalArgumentException(
            "Anonymous Jira processing is restricted to loopback tests");
      if (!"none".equals(authMode)
          && (token.isBlank() || "basic".equals(authMode) && username.isBlank()))
        throw new IllegalArgumentException("Enabled Jira processing requires account credentials");
    }
    if (automationEnabled
        && (automationUsername.isBlank()
            || supportStatus.isBlank()
            || review == null
            || review.acknowledgementStatus().isBlank()
            || review.clarificationStatus().isBlank()))
      throw new IllegalArgumentException(
          "Enabled Jira automation requires an owner and acknowledgement, clarification and support"
              + " statuses");
    if (automationEnabled && !intakeEnabled && !webhookEnabled)
      throw new IllegalArgumentException(
          "Enabled Jira automation requires intake or webhook processing");
    if (logAutomatic && !intakeEnabled)
      throw new IllegalArgumentException("Automatic evidence capture requires Jira intake");
  }

  @Override
  public String toString() {
    return "JiraProcessingProperties[intake="
        + intakeEnabled
        + ", automation="
        + automationEnabled
        + ", webhook="
        + webhookEnabled
        + "]";
  }
}
