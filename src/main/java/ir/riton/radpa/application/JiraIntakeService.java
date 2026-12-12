package ir.riton.radpa.application;

import ir.riton.radpa.domain.*;
import ir.riton.radpa.integration.jira.JiraContent;
import ir.riton.radpa.integration.jira.JiraIntakeReader;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.persistence.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Owns source synchronization and confirmed clarification deadlines in one local transaction. */
@Service
public class JiraIntakeService {
  private static final Pattern JIRA_PRODUCT =
      Pattern.compile("(?im)^\\h*Product\\h*:\\h*(\\S[^\\r\\n]*)");
  private final TicketRepository tickets;
  private final KnowledgeRepository knowledge;
  private final SettingsRepository settings;
  private final JiraClosureReviews closureReviews;
  private final JiraHandoverOutboxRepository handovers;
  private final JiraSourceCache sources;
  private final List<String> urgentPriorities;
  private final Workflow workflow = new Workflow();

  public JiraIntakeService(
      TicketRepository tickets,
      KnowledgeRepository knowledge,
      SettingsRepository settings,
      JiraClosureReviews closureReviews,
      JiraHandoverOutboxRepository handovers,
      JiraSourceCache sources,
      @Value("${radpa.jira.urgent-priorities:Highest}") List<String> urgentPriorities) {
    this.tickets = tickets;
    this.knowledge = knowledge;
    this.settings = settings;
    this.closureReviews = closureReviews;
    this.handovers = handovers;
    this.sources = sources;
    this.urgentPriorities = List.copyOf(urgentPriorities);
  }

  private Settings lock() {
    return settings.lockSettings().orElseThrow();
  }

  private long now(Settings config) {
    return Math.addExact(System.currentTimeMillis(), config.timeOffset);
  }

  private static String limit(String value, int maxLength) {
    if (value.length() <= maxLength) return value;
    int end = Character.isHighSurrogate(value.charAt(maxLength - 1)) ? maxLength - 1 : maxLength;
    return value.substring(0, end);
  }

  @Transactional
  public void receiveJira(IntakeIssue issue, boolean inHumanWorkflow) {
    var s = lock();
    var ticket = tickets.findByJiraIssueId(issue.id()).orElse(null);
    boolean newTicket = ticket == null;
    if (newTicket && issue.closed()) {
      closureReviews.observe(issue, null);
      return;
    }
    sources.put(issue.id(), issue.summary().title());

    long at = now(s);
    if (newTicket) {
      var product = JIRA_PRODUCT.matcher(issue.description());
      var module = product.find() ? limit(product.group(1).strip(), 100) : "نامشخص";
      ticket = Ticket.create(issue.summary().key(), "", module, urgent(issue), at);
      ticket.key = issue.summary().key();
      ticket.jiraIssueId = issue.id();
      ticket.audit("درخواست از جیرا دریافت شد.", at, "internal");
    }

    closureReviews.observe(issue, ticket);
    if ("resolved".equals(ticket.phase)) {
      if (issue.closed()) return;
      // A reopened case remains under explicit human ownership; never silently restart the bot.
      ticket.phase = "handling";
      ticket.humanStarted = true;
      ticket.followupClosed = true;
      ticket.queue = "support";
      ticket.deadline = null;
      ticket.audit(
          "تیکت در جیرا بازگشایی شد؛ رسیدگی در اختیار کارشناس باقی ماند.", now(s), "internal");
    }
    boolean started = (inHumanWorkflow || issue.closed()) && !ticket.humanStarted;
    if (started) workflow.start(ticket, at);

    if (ticket.jiraReplyIds == null) ticket.jiraReplyIds = new LinkedHashSet<>();
    boolean hasNewReply = false;
    for (var reply : issue.replies()) {
      hasNewReply |= ticket.jiraReplyIds.add(reply.id());
    }

    ticket.jiraTitle = issue.summary().title();
    ticket.jiraDescription = issue.description();
    var fingerprint = JiraContent.fingerprint(issue);
    boolean contentChanged = !fingerprint.equals(ticket.jiraContentHash);
    if (contentChanged && !ticket.humanStarted) {
      if (ticket.followupClosed && handovers.hasUndelivered(issue.id())) {
        // New source content before remote handover must be reassessed, not overwritten by an
        // expired snapshot.
        ticket.followupClosed = false;
        handovers.cancel(issue.id());
      }
      ticket.urgent = urgent(issue);
      if (!issue.summary().product().isBlank())
        ticket.module = limit(issue.summary().product(), 100);
      // Rebuild from the current source, including edits and deleted replies. Never retain stale
      // values.
      ticket.fields.clear();
      ticket.deadline = null;
      ticket.waitingSince = null;
      var replyText =
          issue.replies().stream()
              .map(JiraIntakeReader.CustomerReply::body)
              .collect(Collectors.joining("\n"));
      ExplicitFields.extract(ticket.fields, issue.description() + "\n" + replyText);
    }
    ticket.jiraContentHash = fingerprint;
    if (newTicket || contentChanged || hasNewReply || started)
      workflow.analyze(ticket, knowledge.findAllByOrderByCreatedAtDesc(), s.waitMinutes, at);
    if (newTicket) tickets.save(ticket);
  }

  private boolean urgent(IntakeIssue issue) {
    return urgentPriorities.stream()
        .filter(value -> !value.isBlank())
        .anyMatch(value -> value.strip().equalsIgnoreCase(issue.summary().priority()));
  }

  @Transactional
  public void confirmJiraClarification(String issueId, JiraCustomerMessages.WaitReceipt receipt) {
    if (receipt == null) return;
    var config = lock();
    tickets
        .findByJiraIssueId(issueId)
        .ifPresent(
            t -> {
              if (t.humanStarted
                  || t.urgent
                  || t.followupClosed
                  || !"waiting".equals(t.phase)
                  || !Objects.equals(t.jiraContentHash, receipt.contentHash())) return;
              if (t.waitingSince != null && t.waitingSince >= receipt.postedAt()) return;
              t.waitingSince = receipt.postedAt();
              t.deadline = Math.addExact(receipt.postedAt(), config.waitMinutes * 60_000L);
              t.audit(
                  "مهلت انتظار از ثبت موفق درخواست تکمیل اطلاعات در جیرا آغاز شد.",
                  now(config),
                  "internal");
            });
  }
}
