package ir.riton.radpa.web;

import ir.riton.radpa.application.evidence.CaptureJiraEvidence;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class JiraLogController {
  private final CaptureJiraEvidence capture;

  public JiraLogController(CaptureJiraEvidence capture) {
    this.capture = capture;
  }

  @PostMapping(value = "/api/integrations/jira/log-comment", consumes = MediaType.APPLICATION_JSON_VALUE)
  public CaptureJiraEvidence.CaptureResult publish(@RequestBody Ticket request) {
    if (request == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "کلید تیکت لازم است.");
    }
    return capture.capture(request.issueKey());
  }

  public record Ticket(String issueKey) {}
}
