package ir.riton.radpa.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Intake-side outbox operations participate in the workflow transaction. */
@Repository
public class JiraHandoverOutboxRepository {
  private final JdbcTemplate db;

  public JiraHandoverOutboxRepository(JdbcTemplate db) {
    this.db = db;
  }

  public boolean hasUndelivered(String issueId) {
    return Boolean.TRUE.equals(
        db.queryForObject(
            "SELECT COUNT(*)>0 FROM jira_handover_outbox WHERE issue_id=? AND state IN"
                + " ('PENDING','PROCESSING')",
            Boolean.class,
            issueId));
  }

  public void cancel(String issueId) {
    db.update(
        "UPDATE jira_handover_outbox SET state='CANCELLED',lease_token=NULL WHERE issue_id=? AND"
            + " state IN ('PENDING','PROCESSING')",
        issueId);
  }

  public void enqueue(String issueId, long now) {
    db.update(
        """
        INSERT INTO jira_handover_outbox(issue_id,state,available_at)
        VALUES (?,'PENDING',?) ON CONFLICT(issue_id) DO UPDATE
        SET state='PENDING',available_at=excluded.available_at,lease_token=NULL
        WHERE jira_handover_outbox.state='CANCELLED'
        """,
        issueId,
        now);
  }
}
