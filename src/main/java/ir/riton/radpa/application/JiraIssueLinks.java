package ir.riton.radpa.application;

import static ir.riton.radpa.application.JiraDeliveryDiagnostics.Operation.*;
import static ir.riton.radpa.application.JiraDeliveryDiagnostics.report;

import ir.riton.radpa.application.port.DeliveryExecutor;
import ir.riton.radpa.application.port.JiraLinkGateway;
import ir.riton.radpa.domain.DeliveryResult.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Claims before POST. An ambiguous creation is reconciled by reading the actual link, never
 * reposted.
 */
@Service
public final class JiraIssueLinks {
  private final DeliveryExecutor deliveries;
  private final JdbcTemplate db;

  public JiraIssueLinks(JdbcTemplate db, DeliveryExecutor deliveries) {
    this.deliveries = deliveries;
    this.db = db;
  }

  public boolean ensure(
      JiraLinkGateway jira, String source, String sourceId, String target, String actor) {
    if (jira.hasRelatesTo(source, target)) {
      db.update(
          "UPDATE jira_link_delivery SET state='COMPLETE',updated_at=? WHERE source_id=? AND"
              + " target_key=?",
          System.currentTimeMillis(),
          sourceId,
          target);
      return true;
    }
    int claimed =
        db.update(
            """
            INSERT INTO jira_link_delivery(source_id,target_key,state,requested_by,updated_at)
            VALUES (?,?,'POSTING',?,?) ON CONFLICT(source_id,target_key) DO UPDATE
            SET state='POSTING',requested_by=excluded.requested_by,updated_at=excluded.updated_at
            WHERE jira_link_delivery.state='REJECTED'
            """,
            sourceId,
            target,
            actor,
            System.currentTimeMillis());
    if (claimed == 0) return false;
    var result =
        deliveries.execute(
            sourceId + ":" + target,
            () -> {
              jira.createRelatesTo(source, sourceId, target);
              return Boolean.TRUE;
            });
    if (result instanceof Confirmed<?>) {
      db.update(
          "UPDATE jira_link_delivery SET state='COMPLETE' WHERE source_id=? AND target_key=?",
          sourceId,
          target);
      return true;
    }
    report(LINK_CREATE, result);
    if (result instanceof Rejected<?>)
      db.update(
          "UPDATE jira_link_delivery SET state='REJECTED' WHERE source_id=? AND target_key=?",
          sourceId,
          target);
    return false;
  }
}
