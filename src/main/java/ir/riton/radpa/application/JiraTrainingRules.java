package ir.riton.radpa.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.application.port.JiraEvidenceGateway;
import ir.riton.radpa.domain.Workflow;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public final class JiraTrainingRules {
  public record Rule(
      String id,
      String product,
      List<String> terms,
      String sourceKey,
      String sourceQuote,
      String guidance,
      String approvedBy,
      long approvedAt,
      boolean active) {}

  public record Input(
      String product, List<String> terms, String sourceKey, String sourceQuote, String guidance) {}

  private final JdbcTemplate db;
  private final ObjectMapper json;

  public JiraTrainingRules(JdbcTemplate db, ObjectMapper json) {
    this.db = db;
    this.json = json;
  }

  public List<Rule> all() {
    return db.query(
        "SELECT * FROM jira_training_rules ORDER BY approved_at DESC",
        (row, index) ->
            new Rule(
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

  public Rule approve(JiraEvidenceGateway jira, String actor, Input input) {
    if (input == null
        || input.product() == null
        || input.product().isBlank()
        || input.product().length() > 255
        || input.terms() == null
        || input.terms().size() < 2
        || input.terms().size() > 8
        || input.terms().stream()
            .anyMatch(t -> t == null || t.strip().length() < 3 || t.length() > 80)
        || input.sourceKey() == null
        || !input.sourceKey().matches("[A-Z][A-Z0-9_]{0,62}-[0-9]{1,20}")
        || input.sourceQuote() == null
        || input.sourceQuote().length() < 20
        || input.sourceQuote().length() > 2000
        || input.guidance() == null
        || input.guidance().isBlank()
        || input.guidance().length() > 1500)
      throw new IllegalArgumentException(
          "محصول، حداقل دو عبارت مشخص، شاهد ثبت‌شده و راهنمای آموزشی را وارد کنید.");
    var rule =
        new Rule(
            UUID.randomUUID().toString(),
            input.product().strip(),
            input.terms().stream().map(String::strip).distinct().toList(),
            input.sourceKey(),
            input.sourceQuote(),
            input.guidance().strip(),
            actor,
            System.currentTimeMillis(),
            true);
    if (rule.terms().size() < 2 || !evidenceVisible(jira, rule))
      throw new IllegalArgumentException("شاهد عیناً در سابقه قابل دسترس پیدا نشد.");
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
        actor,
        rule.approvedAt());
    return rule;
  }

  public void revoke(String id) {
    if (db.update("UPDATE jira_training_rules SET active=FALSE WHERE id=?", id) != 1)
      throw new IllegalArgumentException("قاعده پیدا نشد.");
  }

  public List<Rule> matching(JiraEvidenceGateway jira, IntakeIssue issue) {
    String text = Workflow.normalize(issue.summary().title() + " " + issue.description());
    return all().stream()
        .filter(Rule::active)
        .filter(r -> r.product().equals(issue.summary().product()))
        .filter(r -> r.terms().stream().allMatch(t -> text.contains(Workflow.normalize(t))))
        .filter(r -> evidenceVisible(jira, r))
        .toList();
  }

  public List<Rule> visible(JiraEvidenceGateway jira) {
    return all().stream().filter(r -> evidenceVisible(jira, r)).toList();
  }

  private boolean evidenceVisible(JiraEvidenceGateway jira, Rule rule) {
    try {
      var source = jira.reviewIssue(rule.sourceKey());
      String text =
          source.issue().summary().title()
              + "\n"
              + source.issue().description()
              + "\n"
              + String.join(
                  "\n", source.comments().stream().filter(c -> !c.startsWith("[RADPA-")).toList());
      return text.contains(rule.sourceQuote());
    } catch (ResponseStatusException failure) {
      if (failure.getStatusCode().value() == 403 || failure.getStatusCode().value() == 404)
        return false;
      throw failure;
    }
  }

  private List<String> parse(String text) {
    try {
      return json.readValue(text, new TypeReference<List<String>>() {});
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private String serialize(List<String> terms) {
    try {
      return json.writeValueAsString(terms);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
