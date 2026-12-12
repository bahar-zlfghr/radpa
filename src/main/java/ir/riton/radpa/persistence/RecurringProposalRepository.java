package ir.riton.radpa.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.RecurringProposal;
import ir.riton.radpa.domain.RecurringProposal.Source;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class RecurringProposalRepository {
  private RecurringProposal map(java.sql.ResultSet row, int index) throws java.sql.SQLException {
    return new RecurringProposal(
        row.getString(1),
        row.getString(2),
        parse(row.getString(3)),
        row.getString(4),
        row.getString(5),
        row.getBoolean(6),
        row.getBoolean(7));
  }

  private final JdbcTemplate db;
  private final ObjectMapper json;

  public RecurringProposalRepository(JdbcTemplate db, ObjectMapper json) {
    this.db = db;
    this.json = json;
  }

  public List<RecurringProposal> list(String username) {
    return db.query(
        "SELECT id,product,sources,state,jira_key,internal_recorded,links_recorded FROM"
            + " jira_recurring_proposals WHERE username=? ORDER BY updated_at DESC",
        this::map,
        username);
  }

  public List<RecurringProposal> shared(String scope) {
    return db.query(
        "SELECT id,product,sources,state,jira_key,internal_recorded,links_recorded FROM"
            + " jira_recurring_proposals WHERE scope_hash=?",
        this::map,
        scope);
  }

  public void saveDraft(
      String id, String username, String scope, String product, List<Source> refs) {
    db.update(
        """
INSERT INTO jira_recurring_proposals(id,username,scope_hash,product,sources,state,updated_at)
VALUES (?,?,?,?,?,'NEW',?) ON CONFLICT(id,username) DO UPDATE
SET sources=excluded.sources,updated_at=excluded.updated_at
WHERE jira_recurring_proposals.state IN ('NEW','CREATED')
""",
        id,
        username,
        scope,
        product,
        serialize(refs),
        System.currentTimeMillis());
  }

  public int claimCreation(String id, String project, String username) {
    return db.update(
        "INSERT INTO jira_improvement_delivery(id,state,project_key,created_by) VALUES"
            + " (?,'CREATING',?,?) ON CONFLICT(id) DO UPDATE SET state='CREATING' WHERE"
            + " jira_improvement_delivery.state='REJECTED'",
        id,
        project,
        username);
  }

  public void markCreating(String username, String id) {
    db.update(
        "UPDATE jira_recurring_proposals SET state='CREATING',updated_at=? WHERE username=? AND"
            + " id=?",
        System.currentTimeMillis(),
        username,
        id);
  }

  @Transactional
  public void rejectCreation(String username, String id) {
    db.update(
        "UPDATE jira_recurring_proposals SET state='REJECTED' WHERE username=? AND id=?",
        username,
        id);
    db.update("UPDATE jira_improvement_delivery SET state='REJECTED' WHERE id=?", id);
  }

  @Transactional
  public void completeCreation(String key, String username, String id) {
    db.update(
        "UPDATE jira_improvement_delivery SET state='CREATED',jira_key=? WHERE id=?", key, id);
    db.update(
        "UPDATE jira_recurring_proposals SET jira_key=?,state='CREATED' WHERE username=? AND id=?",
        key,
        username,
        id);
  }

  public void recordResults(boolean internal, boolean linked, String username, String id) {
    db.update(
        "UPDATE jira_recurring_proposals SET internal_recorded=?,links_recorded=? WHERE username=?"
            + " AND id=?",
        internal,
        linked,
        username,
        id);
  }

  public void dismiss(String username, String id) {
    if (db.update(
            "UPDATE jira_recurring_proposals SET state='DISMISSED' WHERE username=? AND id=? AND"
                + " state IN ('NEW','REJECTED')",
            username,
            id)
        != 1) throw new IllegalArgumentException("این پیشنهاد قابل رد کردن نیست.");
  }

  private String serialize(List<Source> refs) {
    try {
      return json.writeValueAsString(refs);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  private List<Source> parse(String text) {
    try {
      return json.readValue(text, new TypeReference<List<Source>>() {});
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  public record Receipt(String projectKey, String jiraKey) {}

  public Optional<Receipt> receipt(String id) {
    return db
        .query(
            "SELECT project_key,jira_key FROM jira_improvement_delivery WHERE id=?",
            (r, i) -> new Receipt(r.getString(1), r.getString(2)),
            id)
        .stream()
        .findFirst();
  }
}
