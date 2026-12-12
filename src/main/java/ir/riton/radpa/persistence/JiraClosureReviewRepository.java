package ir.riton.radpa.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.ClosureReviewState;
import ir.riton.radpa.domain.JiraClosureReview.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** SQL and serialization only. The caller owns lifecycle decisions and transaction boundaries. */
@Repository
public class JiraClosureReviewRepository {
  private final JdbcTemplate db;
  private final ObjectMapper json;

  public JiraClosureReviewRepository(JdbcTemplate db, ObjectMapper json) {
    this.db = db;
    this.json = json;
  }

  public record Lifecycle(boolean closed, int cycle) {}

  public Optional<Template> latestTemplate() {
    return db
        .query(
            "SELECT version,items FROM jira_closure_templates ORDER BY version DESC LIMIT 1",
            (row, index) -> new Template(row.getLong(1), items(row.getString(2))))
        .stream()
        .findFirst();
  }

  public void insertTemplate(String actor, Template template) {
    db.update(
        "INSERT INTO jira_closure_templates(version,items,created_by) VALUES (?,?,?)",
        template.version(),
        write(template.items()),
        actor);
  }

  public Optional<Lifecycle> lifecycle(String issueId) {
    return db
        .query(
            "SELECT is_closed,cycle FROM jira_issue_lifecycle WHERE issue_id=?",
            (row, index) -> new Lifecycle(row.getBoolean(1), row.getInt(2)),
            issueId)
        .stream()
        .findFirst();
  }

  public void insertLifecycle(String issueId, String key, boolean closed) {
    db.update(
        "INSERT INTO jira_issue_lifecycle(issue_id,issue_key,is_closed,cycle) VALUES (?,?,?,0)",
        issueId,
        key,
        closed);
  }

  public void updateLifecycle(String issueId, boolean closed, int cycle) {
    db.update(
        "UPDATE jira_issue_lifecycle SET is_closed=?,cycle=? WHERE issue_id=?",
        closed,
        cycle,
        issueId);
  }

  public void reopenDrafts(String issueId) {
    db.update(
        "UPDATE jira_closure_reviews SET state='REOPENED',version=version+1 WHERE issue_id=? AND"
            + " state IN ('PENDING','DRAFT')",
        issueId);
  }

  public void insertPending(
      String id, String issueId, String key, int cycle, String owner, Template template, long now) {
    db.update(
        """
INSERT INTO jira_closure_reviews(id,issue_id,issue_key,cycle,owner,template_version,items,answers,state,updated_at)
VALUES (?,?,?,?,?,?,?,?,'PENDING',?)
""",
        id,
        issueId,
        key,
        cycle,
        owner,
        template.version(),
        write(template.items()),
        write(new Answers(Map.of(), "", "", "")),
        now);
  }

  public List<Review> list(String username, int offset) {
    return db.query(
        "SELECT * FROM jira_closure_reviews WHERE owner=? OR owner IS NULL ORDER BY updated_at"
            + " DESC,id LIMIT 100 OFFSET ?",
        this::mapReview,
        username,
        offset);
  }

  public List<Review> pending(String username, int offset) {
    return db.query(
        "SELECT * FROM jira_closure_reviews WHERE owner=? AND state IN ('PENDING','DRAFT') ORDER BY"
            + " updated_at,id LIMIT 100 OFFSET ?",
        this::mapReview,
        username,
        offset);
  }

  public Optional<Review> findVisible(String username, String id) {
    return db
        .query(
            "SELECT * FROM jira_closure_reviews WHERE id=? AND (owner=? OR owner IS NULL)",
            this::mapReview,
            id,
            username)
        .stream()
        .findFirst();
  }

  public boolean claim(String username, String id, long version) {
    return db.update(
            "UPDATE jira_closure_reviews SET owner=?,version=version+1 WHERE id=? AND version=? AND"
                + " owner IS NULL AND state='PENDING'",
            username,
            id,
            version)
        == 1;
  }

  public boolean saveDraft(String username, String id, long version, Answers answers, long now) {
    return db.update(
            "UPDATE jira_closure_reviews SET answers=?,state='DRAFT',version=version+1,updated_at=?"
                + " WHERE id=? AND version=? AND owner=? AND state IN ('PENDING','DRAFT')",
            write(answers),
            now,
            id,
            version,
            username)
        == 1;
  }

  public boolean submit(String username, String id, long version, Answers answers, long now) {
    return db.update(
            "UPDATE jira_closure_reviews SET"
                + " answers=?,state='SUBMITTED',submitted_by=?,version=version+1,updated_at=? WHERE"
                + " id=? AND version=? AND owner=? AND state IN ('PENDING','DRAFT')",
            write(answers),
            username,
            now,
            id,
            version,
            username)
        == 1;
  }

  public boolean claimPublication(String id) {
    return db.update(
            "UPDATE jira_closure_reviews SET state='PUBLISHING',version=version+1 WHERE id=? AND"
                + " state='SUBMITTED'",
            id)
        == 1;
  }

  public void rejectPublication(String id) {
    db.update(
        "UPDATE jira_closure_reviews SET state='SUBMITTED' WHERE id=? AND state='PUBLISHING'", id);
  }

  public void completePublication(String id) {
    db.update(
        "UPDATE jira_closure_reviews SET state='PUBLISHED',version=version+1 WHERE id=? AND"
            + " state='PUBLISHING'",
        id);
  }

  public boolean isCurrentClosedCycle(Review review) {
    return Boolean.TRUE.equals(
        db.queryForObject(
            "SELECT COUNT(*)>0 FROM jira_issue_lifecycle WHERE issue_id=? AND cycle=? AND"
                + " is_closed=TRUE",
            Boolean.class,
            review.issueId(),
            review.cycle()));
  }

  private Review mapReview(ResultSet row, int index) throws SQLException {
    return new Review(
        row.getString("id"),
        row.getString("issue_id"),
        row.getString("issue_key"),
        row.getInt("cycle"),
        row.getString("owner"),
        row.getLong("version"),
        row.getLong("template_version"),
        items(row.getString("items")),
        answers(row.getString("answers")),
        ClosureReviewState.valueOf(row.getString("state")));
  }

  private String write(Object value) {
    try {
      return json.writeValueAsString(value);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException("Cannot encode closure review", e);
    }
  }

  private List<Item> items(String text) {
    try {
      return json.readValue(text, new TypeReference<List<Item>>() {});
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException("Cannot decode closure template", e);
    }
  }

  private Answers answers(String text) {
    try {
      return json.readValue(text, Answers.class);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException("Cannot decode closure answers", e);
    }
  }
}
