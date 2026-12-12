package ir.riton.radpa.persistence;

import static ir.riton.radpa.persistence.LifecycleSql.sources;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.ImprovementDeliveryState;
import ir.riton.radpa.domain.RecurringProposal;
import ir.riton.radpa.domain.RecurringProposal.Source;
import ir.riton.radpa.domain.RecurringProposalState;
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
        RecurringProposalState.valueOf(row.getString(4)),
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
            + " jira_improvement_delivery.state IN ("
            + sources(ImprovementDeliveryState.CREATING, false)
            + ")",
        id,
        project,
        username);
  }

  public void markCreating(String username, String id) {
    setState(username, id, RecurringProposalState.CREATING);
  }

  private void setState(String username, String id, RecurringProposalState target) {
    if (db.update(
            "UPDATE jira_recurring_proposals SET state=?,updated_at=? WHERE username=? AND id=? AND"
                + " state IN ("
                + sources(target)
                + ")",
            target.name(),
            System.currentTimeMillis(),
            username,
            id)
        != 1)
      throw new IllegalArgumentException("وضعیت پیشنهاد تغییر کرده یا این انتقال مجاز نیست.");
  }

  @Transactional
  public void rejectCreation(String username, String id) {
    if (db.update(
            "UPDATE jira_improvement_delivery SET state='REJECTED' WHERE id=? AND state IN ("
                + sources(ImprovementDeliveryState.REJECTED)
                + ")",
            id)
        != 1)
      throw new IllegalStateException("Improvement delivery transition is no longer permitted");
    setState(username, id, RecurringProposalState.REJECTED);
  }

  @Transactional
  public void completeCreation(String key, String username, String id) {
    db.update(
        "UPDATE jira_improvement_delivery SET state='CREATED',jira_key=? WHERE id=? AND state IN ("
            + sources(ImprovementDeliveryState.CREATED)
            + ")",
        key,
        id);
    if (db.update(
            "UPDATE jira_recurring_proposals SET jira_key=?,state='CREATED' WHERE username=? AND"
                + " id=? AND state IN ("
                + sources(RecurringProposalState.CREATED)
                + ")",
            key,
            username,
            id)
        != 1) throw new IllegalArgumentException("پیشنهاد دیگر قابل تأیید نیست.");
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
    setState(username, id, RecurringProposalState.DISMISSED);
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

  public record Receipt(String projectKey, String jiraKey, ImprovementDeliveryState state) {}

  public Optional<Receipt> receipt(String id) {
    return db
        .query(
            "SELECT project_key,jira_key,state FROM jira_improvement_delivery WHERE id=?",
            (r, i) ->
                new Receipt(
                    r.getString(1),
                    r.getString(2),
                    ImprovementDeliveryState.valueOf(r.getString(3))),
            id)
        .stream()
        .findFirst();
  }
}
