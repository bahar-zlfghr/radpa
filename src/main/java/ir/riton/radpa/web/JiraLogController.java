package ir.riton.radpa.web;

import ir.riton.radpa.application.RadpaService;
import ir.riton.radpa.integration.jira.JiraInternalComment;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class JiraLogController {
  private final JiraInternalComment comments;
  private final RadpaService tickets;
  private final boolean logAutomatic;
  private final String readerUrl;

  public JiraLogController(JiraInternalComment comments, RadpaService tickets,
      @Value("${radpa.jira.log-automatic:false}") boolean logAutomatic,
      @Value("${radpa.jira.base-url}") String readerUrl) {
    this.comments = comments;
    this.tickets = tickets;
    this.logAutomatic = logAutomatic;
    this.readerUrl = readerUrl;
  }

  @PostMapping(value = "/api/integrations/jira/log-comment", consumes = MediaType.APPLICATION_JSON_VALUE)
  public JiraInternalComment.Result publish(@RequestBody Ticket request) {
    requireManual();
    return comments.publish(request.issueKey());
  }

  @PostMapping("/api/tickets/{id}/jira-log")
  public JiraInternalComment.Result publishForTicket(@PathVariable String id) {
    requireManual();
    var issue = tickets.jiraReference(id);
    if (!comments.configuredFor(readerUrl))
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "اتصال ثبت لاگ برای همین سایت جیرا تنظیم نشده است.");
    var result = comments.publish(issue.key(), issue.issueId());
    tickets.recordJiraLog(issue.issueId(), result.commentId());
    return result;
  }

  private void requireManual() {
    if (logAutomatic)
      throw new ResponseStatusException(HttpStatus.CONFLICT, "ثبت خلاصهٔ لاگ در حالت خودکار است.");
  }

  public record Ticket(String issueKey) {}
}
