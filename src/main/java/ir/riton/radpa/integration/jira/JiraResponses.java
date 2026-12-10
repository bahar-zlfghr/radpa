package ir.riton.radpa.integration.jira;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraDesk;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class JiraResponses {
  private JiraResponses() {}

  static JsonNode array(JsonNode result, String field) {
    var value = result.path(field);
    if (!value.isArray()) throw upstreamFailure();
    return value;
  }

  static boolean validKey(String key) {
    return key.matches("[A-Za-z][A-Za-z0-9_]{0,62}-[0-9]{1,20}");
  }

  static ResponseStatusException upstreamFailure() {
    return new ResponseStatusException(HttpStatus.BAD_GATEWAY, jiraDesk("readFailed"));
  }
}
