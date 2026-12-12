package ir.riton.radpa.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ProcessingHealthRepository {
  private final JdbcTemplate db;

  public ProcessingHealthRepository(JdbcTemplate db) {
    this.db = db;
  }

  public record Checkpoint(String processor, Long lastSuccessAt, Long lastFailureAt) {}

  public record Backlog(
      long eventsWaiting,
      long eventsProcessing,
      long handoversWaiting,
      long handoversProcessing,
      long unconfirmedWrites,
      long pendingTransitions) {}

  public void completed(String processor, boolean success, long at) {
    db.update(
        """
INSERT INTO processing_checkpoints(processor,last_success_at,last_failure_at) VALUES (?,?,?)
ON CONFLICT(processor) DO UPDATE SET
  last_success_at=COALESCE(excluded.last_success_at,processing_checkpoints.last_success_at),
  last_failure_at=COALESCE(excluded.last_failure_at,processing_checkpoints.last_failure_at)
""",
        processor,
        success ? at : null,
        success ? null : at);
  }

  public List<Checkpoint> checkpoints() {
    return db.query(
        "SELECT processor, last_success_at, last_failure_at FROM processing_checkpoints ORDER BY processor",
        (row, index) ->
            new Checkpoint(
                row.getString("processor"),
                nullableLong(row, "last_success_at"),
                nullableLong(row, "last_failure_at")));
  }

  private static Long nullableLong(ResultSet row, String column) throws SQLException {
    long value = row.getLong(column);
    return row.wasNull() ? null : value;
  }

  public Backlog backlog() {
    return new Backlog(
        count("SELECT COUNT(*) FROM jira_event_inbox WHERE state='PENDING'"),
        count("SELECT COUNT(*) FROM jira_event_inbox WHERE state='PROCESSING'"),
        count("SELECT COUNT(*) FROM jira_handover_outbox WHERE state='PENDING'"),
        count("SELECT COUNT(*) FROM jira_handover_outbox WHERE state='PROCESSING'"),
        count("SELECT COUNT(*) FROM jira_customer_message_delivery WHERE status='POSTING'")
            + count("SELECT COUNT(*) FROM jira_link_delivery WHERE state='POSTING'")
            + count("SELECT COUNT(*) FROM jira_improvement_delivery WHERE state='CREATING'")
            + count("SELECT COUNT(*) FROM jira_training_delivery WHERE state='POSTING'")
            + count("SELECT COUNT(*) FROM jira_closure_reviews WHERE state='PUBLISHING'"),
        count("SELECT COUNT(*) FROM jira_customer_message_delivery WHERE status='SENT'"));
  }

  private long count(String sql) {
    Long value = db.queryForObject(sql, Long.class);
    return value == null ? 0 : value;
  }
}
