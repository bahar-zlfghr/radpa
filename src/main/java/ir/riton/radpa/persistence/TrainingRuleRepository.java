package ir.riton.radpa.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.TrainingRule;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TrainingRuleRepository {
  private final JdbcTemplate db;
  private final ObjectMapper json;

  public TrainingRuleRepository(JdbcTemplate db, ObjectMapper json) {
    this.db = db;
    this.json = json;
  }

  public List<TrainingRule> all() {
    return db.query(
        "SELECT * FROM jira_training_rules ORDER BY approved_at DESC",
        (row, index) ->
            new TrainingRule(
                row.getString("id"),
                row.getString("product"),
                parse(row.getString("terms")),
                row.getString("source_key"),
                row.getString("source_quote"),
                row.getString("guidance"),
                row.getString("approved_by"),
                row.getLong("approved_at"),
                row.getBoolean("active")));
  }

  public void save(TrainingRule rule) {
    db.update(
        "INSERT INTO"
            + " jira_training_rules(id,product,terms,source_key,source_quote,guidance,approved_by,approved_at,active)"
            + " VALUES (?,?,?,?,?,?,?,?,TRUE)",
        rule.id(),
        rule.product(),
        serialize(rule.terms()),
        rule.sourceKey(),
        rule.sourceQuote(),
        rule.guidance(),
        rule.approvedBy(),
        rule.approvedAt());
  }

  public void revoke(String id) {
    if (db.update("UPDATE jira_training_rules SET active=FALSE WHERE id=?", id) != 1)
      throw new IllegalArgumentException("قاعده پیدا نشد.");
  }

  private List<String> parse(String text) {
    try {
      return json.readValue(text, new TypeReference<List<String>>() {});
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  private String serialize(List<String> terms) {
    try {
      return json.writeValueAsString(terms);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }
}
