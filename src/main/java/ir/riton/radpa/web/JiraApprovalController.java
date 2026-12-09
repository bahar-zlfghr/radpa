package ir.riton.radpa.web;

import static ir.riton.radpa.integration.jira.JiraCloudClient.APPROVED_TITLE;
import static ir.riton.radpa.integration.jira.JiraCloudClient.EVIDENCE_KEY;
import static ir.riton.radpa.integration.jira.JiraCloudClient.EVIDENCE_TITLE;
import static ir.riton.radpa.integration.jira.JiraCloudClient.EVIDENCE_URL;
import static ir.riton.radpa.integration.jira.JiraCloudClient.ISSUE_KEY;
import static ir.riton.radpa.integration.jira.JiraCloudClient.ISSUE_URL;
import ir.riton.radpa.ai.OpenAiPreparedClient;
import ir.riton.radpa.integration.jira.JiraCloudClient;
import ir.riton.radpa.integration.jira.JiraHistory;
import ir.riton.radpa.integration.jira.JiraQuestions;
import ir.riton.radpa.integration.jira.JiraReply;
import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/integrations/jira")
public class JiraApprovalController {
  private static final String SESSION_KEY = JiraApprovalController.class.getName() + ".preview";
  private static final Duration APPROVAL_LIFETIME = Duration.ofMinutes(10);
  private final JiraCloudClient jira;
  private final OpenAiPreparedClient ai;

  public JiraApprovalController(JiraCloudClient jira, OpenAiPreparedClient ai) {
    this.jira = jira;
    this.ai = ai;
  }

  @GetMapping("/status")
  public Connection status() {
    return new Connection(jira.configured(), ISSUE_KEY);
  }

  @PostMapping("/preview")
  public Preview preview(HttpSession session) {
    session.removeAttribute(SESSION_KEY);
    var ticket = jira.readTicket();
    String status = switch (ticket.status()) {
      case "new" -> "در انتظار رسیدگی";
      case "indeterminate" -> "در حال رسیدگی";
      case "done" -> "بسته‌شده";
      default -> "نامشخص";
    };
    String title = ticket.approvedTitle() ? APPROVED_TITLE : "تیکت آزمایشی";
    if (!ticket.canApprove()) {
      return new Preview(ISSUE_KEY, ISSUE_URL, title, status, null, null, null,
          "محتوا، برچسب‌ها یا وضعیت تیکت با نمونهٔ بازبینی‌شده مطابقت ندارد.");
    }
    var evidenceVersion = jira.readEvidenceVersion();
    if (evidenceVersion.isEmpty()) {
      return new Preview(ISSUE_KEY, ISSUE_URL, title, status, null, null, null,
          "سابقهٔ تأییدشدهٔ RADPA-3 در دسترس نیست یا تغییر کرده است.");
    }
    var context = new JiraHistory.Context(List.of(JiraHistory.Topic.INVOICE, JiraHistory.Topic.SAVE),
        List.of(new JiraHistory.Signal(JiraQuestions.OCCURRED_AT, 1),
            new JiraHistory.Signal(JiraQuestions.SAMPLE, 1)), 1, true);
    var reply = ai.draftJiraReply(context).reply();
    if (reply == null) {
      return new Preview(ISSUE_KEY, ISSUE_URL, title, status, null, null, null,
          "مدل برای این شاهد پیش‌نویس قابل‌ارسال آماده نکرد.");
    }
    var approval = new Approval(UUID.randomUUID(), ticket.version(), evidenceVersion.get(), reply,
        Instant.now().plus(APPROVAL_LIFETIME));
    session.setAttribute(SESSION_KEY, approval);
    var evidence = new Evidence(EVIDENCE_KEY, EVIDENCE_URL, EVIDENCE_TITLE,
        "در سابقهٔ ساختگی، ساعت تقریبی و شناسهٔ فاکتور آزمایشی به یافتن رخداد ذخیره کمک کردند. "
            + "شرح اولیهٔ تیکت هر دو را جا انداخته است.");
    return new Preview(ISSUE_KEY, ISSUE_URL, title, status, evidence, reply.comment(), approval.id(), null);
  }

  @PostMapping(value = "/publish", consumes = MediaType.APPLICATION_JSON_VALUE)
  public synchronized Publication publish(@RequestBody ApprovalRequest request, HttpSession session) {
    if (!(session.getAttribute(SESSION_KEY) instanceof Approval approval)
        || !approval.id().equals(request.previewId()) || !approval.expiresAt().isAfter(Instant.now())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "پیش‌نمایش معتبر نیست. دوباره تیکت را بخوانید.");
    }
    var ticket = jira.readTicket();
    if (!ticket.canApprove()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "شرایط تیکت تغییر کرده و کامنت ثبت نشد.");
    }
    if (jira.readEvidenceVersion().filter(approval.evidenceVersion()::equals).isEmpty()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "سابقهٔ RADPA-3 تغییر کرده است. دوباره بازبینی کنید.");
    }
    var existing = jira.findExistingComment();
    if (existing.isPresent()) {
      return publication(existing.get(), true);
    }
    if (!approval.version().equals(ticket.version())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "تیکت پس از پیش‌نمایش تغییر کرده است. دوباره بازبینی کنید.");
    }
    return publication(jira.postApprovedComment(approval.reply()), false);
  }

  private static Publication publication(String id, boolean alreadyPosted) {
    return new Publication(ISSUE_URL + "?focusedCommentId=" + id, alreadyPosted);
  }

  public record Connection(boolean configured, String issueKey) {}
  public record Evidence(String issueKey, String issueUrl, String title, String reason) {}
  public record Preview(
      String issueKey, String issueUrl, String title, String status, Evidence evidence,
      String comment, UUID previewId, String blockedReason) {}
  public record ApprovalRequest(UUID previewId) {}
  public record Publication(String commentUrl, boolean alreadyPosted) {}
  private record Approval(UUID id, String version, String evidenceVersion, JiraReply reply, Instant expiresAt) {}
}
