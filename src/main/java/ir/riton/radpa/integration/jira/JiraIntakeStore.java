package ir.riton.radpa.integration.jira;

import ir.riton.radpa.domain.Model;
import ir.riton.radpa.domain.Ticket;
import ir.riton.radpa.persistence.TicketRepository;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

@Service
class JiraIntakeStore {
  private final TicketRepository tickets;

  JiraIntakeStore(TicketRepository tickets) {
    this.tickets = tickets;
  }

  @Transactional
  Ticket synchronizeIssue(JiraCloudClient.IntakeIssue issue) {
    String title = issue.title().isBlank() ? issue.key() : truncate(issue.title().strip(), 180);
    var existing = tickets.lockByJiraIssueId(issue.id());
    if (existing.isEmpty()) {
      var ticket = Ticket.create(title, issue.description(), "Jira Cloud", issue.urgent(), issue.createdAt());
      ticket.key = issue.key();
      ticket.jiraIssueId = issue.id();
      applyStatus(ticket, issue);
      ticket.jiraUpdatedAt = issue.updatedAt().orElse(null);
      ticket.audit("تیکت از Jira Cloud وارد شد.", System.currentTimeMillis(), "internal");
      return tickets.saveAndFlush(ticket);
    }

    var ticket = existing.get();
    if (isOlder(ticket, issue)) return ticket;
    boolean contentChanged = !ticket.title.equals(title) || !ticket.description.equals(issue.description());
    String previousCategory = ticket.jiraStatusCategory;
    boolean categoryChanged = !Objects.equals(previousCategory, statusCategory(issue));
    boolean statusChanged = categoryChanged || !Objects.equals(ticket.jiraStatusName, statusName(issue));
    ticket.key = issue.key();
    ticket.title = title;
    ticket.description = issue.description();
    ticket.urgent = issue.urgent();
    issue.updatedAt().ifPresent(updated -> ticket.jiraUpdatedAt = updated);
    if (categoryChanged && (previousCategory != null || !"new".equals(issue.status()))) {
      applyStatus(ticket, issue);
    } else {
      ticket.jiraStatusCategory = statusCategory(issue);
      ticket.jiraStatusName = statusName(issue);
    }
    if (contentChanged || statusChanged) {
      if (!ticket.jiraCommentAttempted) {
        ticket.suggestions.removeIf(suggestion -> JiraQuestions.isAutomationComment(suggestion.text()));
        ticket.jiraReviewedVersion = null;
      }
      ticket.audit("تیکت با تغییرات Jira همگام شد.", System.currentTimeMillis(), "internal");
    }
    return ticket;
  }

  static boolean isOlder(Ticket ticket, JiraCloudClient.IntakeIssue issue) {
    return ticket.jiraUpdatedAt != null
        && issue.updatedAt().map(updated -> updated < ticket.jiraUpdatedAt).orElse(true);
  }

  @Transactional(readOnly = true)
  List<TicketRepository.JiraAvailability> availabilityBatch(String after, int limit) {
    return tickets.jiraAvailabilityAfter(after, PageRequest.of(0, limit));
  }

  @Transactional
  void recordAvailability(String id, boolean unavailable) {
    tickets.lockByJiraIssueId(id).filter(ticket -> ticket.jiraUnavailable != unavailable).ifPresent(ticket -> {
      ticket.jiraUnavailable = unavailable;
      ticket.audit(unavailable ? "تیکت دیگر در جیرا در دسترس نیست."
          : "دسترسی به تیکت در جیرا دوباره برقرار شد.", System.currentTimeMillis(), "internal");
    });
  }

  private static void applyStatus(Ticket ticket, JiraCloudClient.IntakeIssue issue) {
    ticket.jiraStatusCategory = statusCategory(issue);
    ticket.jiraStatusName = statusName(issue);
    switch (issue.status()) {
      case "done" -> {
        ticket.phase = "resolved";
        ticket.queue = "closed";
      }
      case "indeterminate" -> {
        ticket.phase = "handling";
        ticket.queue = "support";
        ticket.humanStarted = true;
      }
      case "new" -> {
        ticket.phase = ticket.humanStarted ? "handling" : issue.urgent() ? "support" : "new";
        ticket.queue = ticket.humanStarted || issue.urgent() ? "support" : "inbox";
      }
      default -> {
        return;
      }
    }
    ticket.waitingSince = null;
    ticket.deadline = null;
  }

  private static String statusCategory(JiraCloudClient.IntakeIssue issue) {
    return issue.status().isBlank() ? null : truncate(issue.status(), 24);
  }

  private static String statusName(JiraCloudClient.IntakeIssue issue) {
    return issue.statusName().isBlank() ? null : truncate(issue.statusName(), 100);
  }

  @Transactional
  void recordReview(String id, String marker, JiraReply reply) {
    tickets.lockByJiraIssueId(id).filter(JiraIntakeStore::available).ifPresent(ticket -> {
      ticket.jiraReviewedVersion = marker;
      if (reply != null) {
        saveDraft(ticket, reply);
        ticket.audit("پیش‌نویس OpenAI بر پایهٔ سوابق مشابه آماده شد.", System.currentTimeMillis(), "internal");
      }
    });
  }

  @Transactional
  boolean claimPublication(String id, JiraReply reply) {
    var pending = tickets.lockByJiraIssueId(id).filter(JiraIntakeStore::available);
    if (pending.isEmpty()) return false;
    var ticket = pending.get();
    ticket.jiraCommentAttempted = true;
    saveDraft(ticket, reply);
    ticket.audit("ثبت کامنت خودکار Jira آغاز شد.", System.currentTimeMillis(), "internal");
    return true;
  }

  private static void saveDraft(Ticket ticket, JiraReply reply) {
    ticket.suggestions.removeIf(suggestion -> JiraQuestions.isAutomationComment(suggestion.text()));
    ticket.suggestions.add(new Model.Suggestion(reply.comment(), List.of(), System.currentTimeMillis()));
  }

  @Transactional
  void recordPublication(String id, String commentId, boolean existing) {
    tickets.lockByJiraIssueId(id).ifPresent(ticket -> {
      if (ticket.jiraCommentId != null) return;
      ticket.jiraCommentAttempted = true;
      ticket.jiraCommentId = commentId;
      ticket.audit(existing ? "کامنت پیشین ردپا در Jira پیدا شد." : "کامنت خودکار ردپا در Jira ثبت شد.",
          System.currentTimeMillis(), "comment");
    });
  }

  @Transactional
  void recordUncertainPublication(String id) {
    tickets.lockByJiraIssueId(id).ifPresent(ticket -> ticket.audit(
        "ثبت کامنت در Jira تأیید نشد. برای جلوگیری از تکرار، نتیجه را در Jira بررسی کنید.",
        System.currentTimeMillis(), "internal"));
  }

  static boolean available(Ticket ticket) {
    return !ticket.jiraUnavailable && !ticket.jiraCommentAttempted && !ticket.humanStarted && !ticket.urgent
        && !"resolved".equals(ticket.phase);
  }

  private static String truncate(String value, int limit) {
    if (value.length() <= limit) return value;
    int end = Character.isHighSurrogate(value.charAt(limit - 1)) ? limit - 1 : limit;
    return value.substring(0, end);
  }
}
