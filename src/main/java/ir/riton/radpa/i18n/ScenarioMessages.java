package ir.riton.radpa.i18n;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;

public final class ScenarioMessages {
  private static final String JIRA_DESK = "jira-desk";

  private ScenarioMessages() {}

  public static String jiraDesk(String key) {
    return bundle(JIRA_DESK).getString(key);
  }

  public static String jiraReview(String key) {
    return bundle("jira-review").getString(key);
  }

  public static String jiraEmail(String key) {
    return bundle("jira-email").getString(key);
  }

  public static Map<String, String> workspace() {
    Map<String, String> messages = new LinkedHashMap<>();
    for (String scenario : new String[]{JIRA_DESK, "jira-review", "jira-email", "workspace", "tickets", "knowledge", "evaluation", "users", "settings"}) {
      ResourceBundle bundle = bundle(scenario);
      for (String key : bundle.keySet()) {
        messages.put(scenario + "." + key, bundle.getString(key));
      }
    }
    return messages;
  }

  private static ResourceBundle bundle(String scenario) {
    return ResourceBundle.getBundle("messages." + scenario, Locale.ROOT);
  }
}
