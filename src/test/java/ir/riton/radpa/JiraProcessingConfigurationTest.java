package ir.riton.radpa;

import static org.assertj.core.api.Assertions.*;

import ir.riton.radpa.configuration.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class JiraProcessingConfigurationTest {
  private final ApplicationContextRunner context =
      new ApplicationContextRunner().withUserConfiguration(ProcessingConfiguration.class);

  @Test
  void disabledDemoNeedsNoExternalCredentials() {
    context.run(
        ctx -> {
          assertThat(ctx).hasNotFailed();
          assertThat(ctx.getBean(JiraProcessingProperties.class).automationEnabled()).isFalse();
        });
  }

  @Test
  void incompleteEnabledFeaturesFailAtBindingWithoutExposingSecrets() {
    context
        .withPropertyValues(
            "radpa.jira.webhook-enabled=true", "radpa.jira.webhook-secret=private-short")
        .run(
            ctx -> {
              assertThat(ctx).hasFailed();
              assertThat(rootMessage(ctx.getStartupFailure()))
                  .contains("at least 32")
                  .doesNotContain("private-short");
            });
    context
        .withPropertyValues("radpa.jira.intake-enabled=true")
        .run(ctx -> assertThat(ctx).hasFailed());
    context
        .withPropertyValues(
            "radpa.jira.intake-enabled=true",
            "radpa.jira.base-url=https://test.example",
            "radpa.jira.jql=project = TEST")
        .run(
            ctx -> {
              assertThat(ctx).hasFailed();
              assertThat(rootMessage(ctx.getStartupFailure())).contains("credentials");
            });
  }

  @Test
  void enabledAutomationRequiresOwnerAndStatusMappingsAndAnIntakeTrigger() {
    var values =
        new HashMap<String, Object>(
            Map.of(
                "base-url",
                "https://test.example",
                "jql",
                "project = TEST",
                "username",
                "fixture",
                "token",
                "private-token",
                "intake-enabled",
                true,
                "automation-enabled",
                true));
    assertThatThrownBy(() -> JiraSettingsFixtures.bind(values))
        .hasRootCauseMessage(
            "Enabled Jira automation requires an owner and acknowledgement, clarification and"
                + " support statuses");
    values.put("automation-username", "analyst");
    values.put("support-status", "Support");
    var settings = JiraSettingsFixtures.bind(values);
    assertThat(settings.automationEnabled()).isTrue();
    assertThat(settings.toString()).doesNotContain("private-token", "fixture", "https://");
    values.put("intake-enabled", false);
    assertThatThrownBy(() -> JiraSettingsFixtures.bind(values))
        .hasRootCauseMessage("Enabled Jira automation requires intake or webhook processing");
  }

  private String rootMessage(Throwable error) {
    while (error.getCause() != null) error = error.getCause();
    return error.getMessage();
  }
}
