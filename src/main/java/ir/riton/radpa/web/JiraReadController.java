package ir.riton.radpa.web;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraDesk;

import ir.riton.radpa.integration.jira.JiraReader;
import ir.riton.radpa.integration.jira.JiraInternalComment;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/integrations/jira")
public class JiraReadController {
  private final JiraReader reader;
  private final JiraInternalComment internalComments;
  private final String readerUrl;
  private final boolean logAutomatic;
  private final boolean deskEnabled;

  public JiraReadController(List<JiraReader> readers, JiraInternalComment internalComments,
      @Value("${radpa.jira.provider}") String provider,
      @Value("${radpa.jira.base-url}") String readerUrl,
      @Value("${radpa.jira.log-automatic:false}") boolean logAutomatic,
      @Value("${radpa.jira.intake-enabled:false}") boolean deskEnabled) {
    var matches = readers.stream().filter(adapter -> provider.equals(adapter.provider())).toList();
    if (matches.size() != 1) throw new IllegalArgumentException("Select exactly one Jira reader provider.");
    reader = matches.getFirst();
    this.internalComments = internalComments;
    this.readerUrl = readerUrl;
    this.logAutomatic = logAutomatic;
    this.deskEnabled = deskEnabled;
  }

  @GetMapping("/status")
  public Map<String, Boolean> status(@RequestParam(defaultValue = "false") boolean verify) {
    var status = new LinkedHashMap<String, Boolean>();
    status.put("configured", reader.configured());
    status.put("internalCommentsConfigured", internalComments.configuredFor(readerUrl));
    status.put("logAutomatic", logAutomatic);
    if (verify && reader.configured()) {
      reader.list(null);
      status.put("reachable", true);
    }
    return status;
  }

  @GetMapping("/issues")
  public JiraReader.Page list(@RequestParam(required = false) String cursor) {
    requireConfigured();
    if (cursor != null && (cursor.isBlank() || cursor.length() > 4096)) {
      throw new IllegalArgumentException(jiraDesk("invalidPage"));
    }
    return reader.list(cursor);
  }

  @GetMapping("/desk")
  public JiraReader.Page desk(@RequestParam(required = false) String cursor) {
    if (!deskEnabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND, jiraDesk("disabled"));
    requireConfigured();
    if (cursor != null && (cursor.isBlank() || cursor.length() > 4096)) {
      throw new IllegalArgumentException(jiraDesk("invalidPage"));
    }
    return reader.deskPage(cursor);
  }

  @GetMapping("/desk/options")
  public JiraReader.DeskOptions deskOptions() {
    if (!deskEnabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND, jiraDesk("disabled"));
    requireConfigured();
    return reader.deskOptions();
  }

  @GetMapping("/issues/{key}")
  public JiraReader.Issue read(@PathVariable String key) {
    requireConfigured();
    return reader.read(key);
  }

  private void requireConfigured() {
    if (!reader.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, jiraDesk("notConfigured"));
  }
}
