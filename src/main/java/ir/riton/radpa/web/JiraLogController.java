package ir.riton.radpa.web;

import ir.riton.radpa.application.RadpaService;
import ir.riton.radpa.application.evidence.CaptureJiraEvidence;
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
  private final ir.riton.radpa.integration.jira.AtlassianJiraReader reader;
  private final CaptureJiraEvidence capture;
  private final JiraInternalComment comments;
  private final RadpaService tickets;
  private final boolean logAutomatic;
  private final String readerUrl;

  public JiraLogController(ir.riton.radpa.integration.jira.AtlassianJiraReader reader, CaptureJiraEvidence capture, JiraInternalComment comments, RadpaService tickets,
      @Value("${radpa.jira.log-automatic:false}") boolean logAutomatic,
      @Value("${radpa.jira.base-url}") String readerUrl) {
    this.reader = reader;
    this.capture = capture;
    this.comments = comments;
    this.tickets = tickets;
    this.logAutomatic = logAutomatic;
    this.readerUrl = readerUrl;
  }

  @PostMapping("/api/integrations/jira/evidence-preview")
  public CaptureJiraEvidence.PreparedEvidence preview(@RequestBody Ticket ticket) {
    if (ticket.issueKey() == null || !ticket.issueKey().matches("[A-Z][A-Z0-9]{1,19}-[1-9][0-9]{0,15}"))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Jira key");
    return capture.prepare(JiraInternalComment.previewTicket(reader.read(ticket.issueKey())));
  }

  @PostMapping(value = "/api/integrations/jira/log-comment", consumes = MediaType.APPLICATION_JSON_VALUE)
  public CaptureJiraEvidence.CaptureResult publish(@RequestBody Ticket request) {
    requireManual();
    if (request == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "کلید تیکت لازم است.");
    }
    requireMatchingJiraSite();
    return capture.capture(request.issueKey());
  }

  @PostMapping("/api/tickets/{id}/jira-log")
  public CaptureJiraEvidence.CaptureResult publishForTicket(@PathVariable String id) {
    requireManual();
    var issue = tickets.jiraReference(id);
    requireMatchingJiraSite();
    if (issue.issueId() == null || issue.issueId().isBlank()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "شناسهٔ تیکت در منبع Jira موجود نیست.");
    }
    var result = capture.capture(issue.key(), issue.issueId());
    tickets.recordJiraLog(issue.issueId(), result.commentId());
    return result;
  }

  private void requireManual() {
    if (logAutomatic) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "ثبت خلاصهٔ لاگ در حالت خودکار است.");
    }
  }

  private void requireMatchingJiraSite() {
    if (!comments.configuredFor(readerUrl)) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
          "اتصال ثبت شواهد برای همین سایت Jira تنظیم نشده است.");
    }
  }

  public record Ticket(String issueKey) {}
}
