package ir.riton.radpa.web;

import ir.riton.radpa.integration.jira.JiraInternalComment;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class JiraLogController {
  private final JiraInternalComment comments;

  public JiraLogController(JiraInternalComment comments) {
    this.comments = comments;
  }

  @PostMapping(value = "/api/integrations/jira/log-comment", consumes = MediaType.APPLICATION_JSON_VALUE)
  public JiraInternalComment.Result publish(@RequestBody Ticket request) {
    return comments.publish(request.issueKey());
  }

  public record Ticket(String issueKey) {}
}
