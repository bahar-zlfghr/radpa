package ir.riton.radpa.web;

import ir.riton.radpa.integration.jira.JiraReader;
import ir.riton.radpa.integration.jira.JiraInternalComment;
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

  public JiraReadController(List<JiraReader> readers, JiraInternalComment internalComments,
      @Value("${radpa.jira.provider}") String provider) {
    var matches = readers.stream().filter(adapter -> provider.equals(adapter.provider())).toList();
    if (matches.size() != 1) throw new IllegalArgumentException("Select exactly one Jira reader provider.");
    reader = matches.getFirst();
    this.internalComments = internalComments;
  }

  @GetMapping("/status")
  public Map<String, Boolean> status() {
    return Map.of("configured", reader.configured(), "internalCommentsConfigured", internalComments.configured());
  }

  @GetMapping("/issues")
  public JiraReader.Page list(@RequestParam(required = false) String cursor) {
    requireConfigured();
    if (cursor != null && (cursor.isBlank() || cursor.length() > 4096)) {
      throw new IllegalArgumentException("صفحهٔ Jira معتبر نیست.");
    }
    return reader.list(cursor);
  }

  @GetMapping("/issues/{key}")
  public JiraReader.Issue read(@PathVariable String key) {
    requireConfigured();
    return reader.read(key);
  }

  private void requireConfigured() {
    if (!reader.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "اتصال Jira تنظیم نشده است.");
  }
}
