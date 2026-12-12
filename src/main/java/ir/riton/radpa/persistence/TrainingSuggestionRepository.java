package ir.riton.radpa.persistence;

import static ir.riton.radpa.persistence.LifecycleSql.sources;

import ir.riton.radpa.domain.TrainingDeliveryState;
import ir.riton.radpa.domain.TrainingSuggestion;
import ir.riton.radpa.domain.TrainingSuggestionState;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class TrainingSuggestionRepository {
  private static final RowMapper<TrainingSuggestion> MAPPER =
      (row, index) ->
          new TrainingSuggestion(
              row.getString("id"),
              row.getString("issue_key"),
              row.getString("rule_id"),
              row.getString("body"),
              row.getString("body_hash"),
              TrainingSuggestionState.valueOf(row.getString("state")),
              row.getBoolean("internal_recorded"),
              row.getString("source_key"),
              row.getString("source_quote"));
  private final JdbcTemplate db;

  public TrainingSuggestionRepository(JdbcTemplate db) {
    this.db = db;
  }

  public List<TrainingSuggestion> list(String username) {
    return db.query(
        """
SELECT s.*,r.source_key,r.source_quote FROM jira_training_suggestions s
JOIN jira_training_rules r ON r.id=s.rule_id WHERE username=? ORDER BY updated_at DESC LIMIT 100
""",
        MAPPER,
        username);
  }

  public Optional<String> findId(String issueId, String ruleId, String username) {
    return db
        .query(
            "SELECT id FROM jira_training_suggestions WHERE issue_id=? AND rule_id=? AND"
                + " username=?",
            (row, index) -> row.getString(1),
            issueId,
            ruleId,
            username)
        .stream()
        .findFirst();
  }

  public void saveDraft(
      String id,
      String username,
      String issueId,
      String key,
      String ruleId,
      String contentHash,
      String body,
      String bodyHash) {
    db.update(
        """
INSERT INTO jira_training_suggestions(id,username,issue_id,issue_key,rule_id,content_hash,body,body_hash,state,updated_at)
VALUES (?,?,?,?,?,?,?,?,'NEW',?) ON CONFLICT(id) DO UPDATE SET content_hash=excluded.content_hash,
  body=excluded.body,body_hash=excluded.body_hash,updated_at=excluded.updated_at
WHERE jira_training_suggestions.state='NEW' AND jira_training_suggestions.username=excluded.username
""",
        id,
        username,
        issueId,
        key,
        ruleId,
        contentHash,
        body,
        bodyHash,
        System.currentTimeMillis());
  }

  public String contentHash(String id) {
    return db.queryForObject(
        "SELECT content_hash FROM jira_training_suggestions WHERE id=?", String.class, id);
  }

  public void markInternal(String id) {
    db.update("UPDATE jira_training_suggestions SET internal_recorded=TRUE WHERE id=?", id);
  }

  public void recordInternal(String username, String id) {
    setState(TrainingSuggestionState.RECORDED, id, username);
  }

  public int claimDelivery(String issueId, String ruleId, String bodyHash) {
    return db.update(
        """
        INSERT INTO jira_training_delivery(issue_id,rule_id,state,body_hash,updated_at)
        VALUES (?,?,'POSTING',?,?) ON CONFLICT(issue_id,rule_id) DO UPDATE
        SET state='POSTING',body_hash=excluded.body_hash,updated_at=excluded.updated_at
        WHERE jira_training_delivery.state IN (%s)
        """
            .formatted(sources(TrainingDeliveryState.POSTING, false)),
        issueId,
        ruleId,
        bodyHash,
        System.currentTimeMillis());
  }

  public void deliveryState(String issueId, String ruleId, TrainingDeliveryState state) {
    if (db.update(
            "UPDATE jira_training_delivery SET state=? WHERE issue_id=? AND rule_id=? AND state IN"
                + " ("
                + sources(state)
                + ")",
            state.name(),
            issueId,
            ruleId)
        != 1)
      throw new IllegalStateException("Training delivery transition is no longer permitted");
  }

  public void setState(TrainingSuggestionState state, String id, String username) {
    if (db.update(
            "UPDATE jira_training_suggestions SET state=? WHERE id=? AND username=? AND state IN ("
                + sources(state)
                + ")",
            state.name(),
            id,
            username)
        != 1)
      throw new IllegalArgumentException("وضعیت پیشنهاد تغییر کرده یا این انتقال مجاز نیست.");
  }

  public String issueId(String id) {
    return db.queryForObject(
        "SELECT issue_id FROM jira_training_suggestions WHERE id=?", String.class, id);
  }

  public void reconcileDelivery(String commentId, String issueId, String ruleId) {
    db.update(
        "UPDATE jira_training_delivery SET state='SENT',public_comment_id=? WHERE issue_id=? AND"
            + " rule_id=? AND state='POSTING'",
        commentId,
        issueId,
        ruleId);
  }

  public void dismiss(String username, String id) {
    setState(TrainingSuggestionState.DISMISSED, id, username);
  }

  public TrainingSuggestion owned(String username, String id) {
    return db
        .query(
            "SELECT s.*,r.source_key,r.source_quote FROM jira_training_suggestions s JOIN"
                + " jira_training_rules r ON r.id=s.rule_id WHERE s.id=? AND s.username=?",
            MAPPER,
            id,
            username)
        .stream()
        .findFirst()
        .orElseThrow(
            () -> new IllegalArgumentException("پیشنهاد پیدا نشد یا متعلق به کارشناس دیگری است."));
  }

  public record Delivery(TrainingDeliveryState state, String bodyHash, long updatedAt) {}

  public Optional<Delivery> delivery(String issueId, String ruleId) {
    return db
        .query(
            "SELECT state,body_hash,updated_at FROM jira_training_delivery WHERE issue_id=? AND"
                + " rule_id=?",
            (r, i) ->
                new Delivery(
                    TrainingDeliveryState.valueOf(r.getString(1)), r.getString(2), r.getLong(3)),
            issueId,
            ruleId)
        .stream()
        .findFirst();
  }
}
