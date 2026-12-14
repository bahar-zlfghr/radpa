package ir.riton.radpa.application;

import ir.riton.radpa.configuration.JiraProcessingProperties;
import ir.riton.radpa.domain.Model;
import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import ir.riton.radpa.persistence.TicketRepository;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** A retryable status operation: remote target state is rechecked rather than blindly repeated. */
@Component
public final class JiraHandoverDelivery {
  private final JdbcTemplate db;
  private final TicketRepository tickets;
  private final AtlassianJiraReader jira;
  private final JiraAutomation automation;
  private final String target;
  private final RadpaService service;

  public JiraHandoverDelivery(
      JdbcTemplate db,
      TicketRepository tickets,
      AtlassianJiraReader jira,
      JiraAutomation automation,
      RadpaService service,
      JiraProcessingProperties settings) {
    this.db = db;
    this.tickets = tickets;
    this.jira = jira;
    this.automation = automation;
    this.target = settings.supportStatus();
    this.service = service;
  }

  @Scheduled(fixedDelayString = "${radpa.scheduler-delay-ms:5000}", initialDelay = 5000)
  public void deliver() {
    if (!automation.enabled() || target.isBlank() || !jira.configured()) return;
    var due =
        db.queryForList(
            "SELECT issue_id FROM jira_handover_outbox WHERE state IN ('PENDING','PROCESSING') "
                + "AND available_at<=? LIMIT 25",
            String.class,
            System.currentTimeMillis());
    for (String id : due) {
      long now = System.currentTimeMillis();
      String token = UUID.randomUUID().toString();
      if (db.update(
              "UPDATE jira_handover_outbox SET state='PROCESSING',lease_token=?,available_at=? "
                  + "WHERE issue_id=? AND state IN ('PENDING','PROCESSING') AND available_at<=?",
              token,
              now + 300_000,
              id,
              now)
          != 1) continue;
      try {
        var ticket = tickets.findByJiraIssueId(id).orElse(null);
        if (ticket == null
            || ticket.humanStarted
            || ticket.missing.isEmpty()
            || !ticket.followupClosed) {
          finish(id, token, "CANCELLED");
          continue;
        }
        // Use the same product metadata as intake so an unchanged source keeps its fingerprint.
        var current = jira.readForIntake(ticket.key, true);
        if (!id.equals(current.id())) {
          finish(id, token, "CANCELLED");
          continue;
        }
        service.receiveJira(current, false);
        ticket = tickets.findByJiraIssueId(id).orElseThrow();
        if (ticket.humanStarted || ticket.missing.isEmpty() || !ticket.followupClosed) {
          finish(id, token, "CANCELLED");
          continue;
        }
        jira.requireWritable(ticket.key, id);
        String missing =
            String.join("، ", ticket.missing.stream().map(Model.FIELD_LABELS::get).toList());
        jira.publishReviewNote(
            ticket.key,
            "[RADPA-WAIT-EXPIRED:" + id + "]",
            "مهلت تکمیل اطلاعات پایان یافت. پرونده برای رسیدگی پشتیبانی تحویل شد. نواقص باقی‌مانده:"
                + " "
                + missing);
        jira.transitionCustomerMessage(ticket.key, id, target);
        finish(id, token, "COMPLETE");
      } catch (RuntimeException failure) {
        finish(id, token, "PENDING");
      }
    }
  }

  private void finish(String id, String token, String state) {
    db.update(
        "UPDATE jira_handover_outbox SET state=?,available_at=?,lease_token=NULL WHERE issue_id=?"
            + " AND lease_token=?",
        state,
        System.currentTimeMillis() + 30_000,
        id,
        token);
  }
}
