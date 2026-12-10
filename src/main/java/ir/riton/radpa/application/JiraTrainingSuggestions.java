package ir.riton.radpa.application;

import static ir.riton.radpa.application.JiraDeliveryDiagnostics.Operation.*;
import static ir.riton.radpa.application.JiraDeliveryDiagnostics.report;

import ir.riton.radpa.application.port.JiraTrainingGateway;
import ir.riton.radpa.integration.jira.*;
import ir.riton.radpa.persistence.TicketRepository;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;

@Service
public final class JiraTrainingSuggestions {
  public record Suggestion(
      String id,
      String issueKey,
      String ruleId,
      String body,
      String bodyHash,
      String state,
      boolean internalRecorded,
      String sourceKey,
      String sourceQuote) {}

  private final JdbcTemplate db;
  private final JiraTrainingRules rules;
  private final JiraAssistancePolicies policies;
  private final TicketRepository tickets;
  private final RadpaService service;

  public JiraTrainingSuggestions(
      JdbcTemplate db,
      JiraTrainingRules rules,
      JiraAssistancePolicies policies,
      TicketRepository tickets,
      RadpaService service) {
    this.db = db;
    this.rules = rules;
    this.policies = policies;
    this.tickets = tickets;
    this.service = service;
  }

  public List<Suggestion> list(String username) {
    return db.query(
        """
SELECT s.*,r.source_key,r.source_quote FROM jira_training_suggestions s
JOIN jira_training_rules r ON r.id=s.rule_id WHERE username=? ORDER BY updated_at DESC LIMIT 100
""",
        (row, index) ->
            new Suggestion(
                row.getString("id"),
                row.getString("issue_key"),
                row.getString("rule_id"),
                row.getString("body"),
                row.getString("body_hash"),
                row.getString("state"),
                row.getBoolean("internal_recorded"),
                row.getString("source_key"),
                row.getString("source_quote")),
        username);
  }

  public List<Suggestion> evaluate(JiraTrainingGateway jira, String username, String key) {
    var local =
        tickets
            .findByKey(key)
            .orElseThrow(() -> new IllegalArgumentException("تیکت را ابتدا در میز ردپا باز کنید."));
    var issue = jira.readForIntake(key, true);
    if (!Objects.equals(local.jiraIssueId, issue.id()) || issue.closed()) return list(username);
    service.receiveJira(issue, false);
    var matched = rules.matching(jira, issue);
    if (matched.isEmpty())
      return list(username); // No heuristic or AI guess becomes an educational verdict.
    if (matched.stream().map(JiraTrainingRules.Rule::guidance).distinct().count() != 1)
      throw new IllegalArgumentException("راهنماهای آموزشی متعارض‌اند؛ تصمیم با کارشناس است.");
    var rule = matched.getFirst();
    var policy = policies.get(username);
    String body = policy.trainingTemplate().replace("{guidance}", rule.guidance());
    if (body.length() > 4000)
      throw new IllegalArgumentException("پیام آموزشی بیش از حد طولانی است.");
    String id =
        db
            .query(
                "SELECT id FROM jira_training_suggestions WHERE issue_id=? AND rule_id=? AND"
                    + " username=?",
                (row, index) -> row.getString(1),
                issue.id(),
                rule.id(),
                username)
            .stream()
            .findFirst()
            .orElseGet(() -> JiraContent.bodyHash(issue.id() + "|" + rule.id() + "|" + username));
    db.update(
        """
INSERT INTO jira_training_suggestions(id,username,issue_id,issue_key,rule_id,content_hash,body,body_hash,state,updated_at)
VALUES (?,?,?,?,?,?,?,?,'NEW',?) ON CONFLICT(id) DO UPDATE SET content_hash=excluded.content_hash,
  body=excluded.body,body_hash=excluded.body_hash,updated_at=excluded.updated_at
WHERE jira_training_suggestions.state='NEW' AND jira_training_suggestions.username=excluded.username
""",
        id,
        username,
        issue.id(),
        key,
        rule.id(),
        JiraContent.fingerprint(issue),
        body,
        JiraContent.bodyHash(body),
        System.currentTimeMillis());
    if (policy.trainingMode() == JiraAssistancePolicies.Mode.AUTOMATIC && !local.humanStarted)
      approve(jira, username, id, JiraContent.bodyHash(body));
    return list(username);
  }

  public Suggestion approve(
      JiraTrainingGateway jira, String username, String id, String expectedBodyHash) {
    var suggestion = owned(username, id);
    if (!suggestion.bodyHash().equals(expectedBodyHash))
      throw new IllegalArgumentException("پیش‌نویس تغییر کرده است؛ دوباره آن را بخوانید.");
    if (!"NEW".equals(suggestion.state()) && !"REJECTED".equals(suggestion.state()))
      return suggestion;
    var issue = jira.readForIntake(suggestion.issueKey(), true);
    String saved =
        db.queryForObject(
            "SELECT content_hash FROM jira_training_suggestions WHERE id=?", String.class, id);
    if (!JiraContent.fingerprint(issue).equals(saved))
      throw new IllegalArgumentException("تیکت تغییر کرده است؛ دوباره بررسی کنید.");
    var matching = rules.matching(jira, issue);
    if (matching.stream().noneMatch(r -> r.id().equals(suggestion.ruleId()))
        || matching.stream().map(JiraTrainingRules.Rule::guidance).distinct().count() != 1)
      throw new IllegalArgumentException("شاهد آموزشی دیگر معتبر یا یکتا نیست.");
    jira.requireWritable(issue.summary().key(), issue.id());
    jira.publishReviewNote(
        suggestion.issueKey(),
        "[RADPA-TRAINING:" + JiraContent.bodyHash(issue.id() + "|" + suggestion.ruleId()) + "]",
        "پیشنهاد آموزشی بر پایهٔ سابقهٔ "
            + suggestion.sourceKey()
            + "\nشاهد: "
            + suggestion.sourceQuote()
            + "\nراهنمای تأییدشده: "
            + suggestion.body());
    db.update("UPDATE jira_training_suggestions SET internal_recorded=TRUE WHERE id=?", id);
    if (!policies.get(username).trainingPublic()) {
      db.update(
          "UPDATE jira_training_suggestions SET state='RECORDED' WHERE id=? AND state IN"
              + " ('NEW','REJECTED')",
          id);
      return owned(username, id);
    }
    int claimed =
        db.update(
            """
            INSERT INTO jira_training_delivery(issue_id,rule_id,state,body_hash,updated_at)
            VALUES (?,?,'POSTING',?,?) ON CONFLICT(issue_id,rule_id) DO UPDATE
            SET state='POSTING',body_hash=excluded.body_hash,updated_at=excluded.updated_at
            WHERE jira_training_delivery.state='REJECTED'
            """,
            issue.id(),
            suggestion.ruleId(),
            suggestion.bodyHash(),
            System.currentTimeMillis());
    if (claimed == 1) {
      try {
        if (jira.publishCustomerMessage(suggestion.issueKey(), suggestion.body()))
          deliveryState(issue.id(), suggestion.ruleId(), "SENT");
      } catch (org.springframework.web.server.ResponseStatusException notPosted) {
        report(TRAINING_PUBLIC_MESSAGE, notPosted);
        deliveryState(issue.id(), suggestion.ruleId(), "REJECTED");
        syncDelivery(username, id, issue.id(), suggestion);
        throw notPosted;
      } catch (RestClientResponseException failure) {
        report(TRAINING_PUBLIC_MESSAGE, failure);
        if (failure.getStatusCode().is4xxClientError() && failure.getStatusCode().value() != 408)
          deliveryState(issue.id(), suggestion.ruleId(), "REJECTED");
      } catch (RuntimeException unknown) {
        report(
            TRAINING_PUBLIC_MESSAGE,
            unknown); /* Keep the shared POSTING receipt; never resend an unknown outcome. */
      }
    }
    return syncDelivery(username, id, issue.id(), suggestion);
  }

  private void deliveryState(String issueId, String ruleId, String state) {
    db.update(
        "UPDATE jira_training_delivery SET state=? WHERE issue_id=? AND rule_id=?",
        state,
        issueId,
        ruleId);
  }

  private Suggestion syncDelivery(
      String username, String id, String issueId, Suggestion suggestion) {
    var receipt =
        db.queryForMap(
            "SELECT state,body_hash FROM jira_training_delivery WHERE issue_id=? AND rule_id=?",
            issueId,
            suggestion.ruleId());
    if (!suggestion.bodyHash().equals(receipt.get("body_hash")))
      throw new IllegalArgumentException(
          "پیام دیگری برای این راهنما ارسال شده یا در انتظار تعیین نتیجه است؛ ارسال دوباره مجاز"
              + " نیست.");
    db.update(
        "UPDATE jira_training_suggestions SET state=? WHERE id=? AND username=?",
        receipt.get("state"),
        id,
        username);
    return owned(username, id);
  }

  public Suggestion reconcile(
      JiraTrainingGateway jira, String username, String id, String commentId) {
    var suggestion = owned(username, id);
    String issueId =
        db.queryForObject(
            "SELECT issue_id FROM jira_training_suggestions WHERE id=?", String.class, id);
    var receipts =
        db.queryForList(
            "SELECT state,body_hash,updated_at FROM jira_training_delivery WHERE issue_id=? AND"
                + " rule_id=?",
            issueId,
            suggestion.ruleId());
    if (receipts.isEmpty()) throw new IllegalArgumentException("رسید ارسال پیدا نشد.");
    var receipt = receipts.getFirst();
    if ("SENT".equals(receipt.get("state"))) return syncDelivery(username, id, issueId, suggestion);
    if (!"POSTING".equals(receipt.get("state"))
        || ((Number) receipt.get("updated_at")).longValue() > System.currentTimeMillis() - 60_000
        || !suggestion.bodyHash().equals(receipt.get("body_hash"))
        || !suggestion
            .bodyHash()
            .equals(JiraContent.bodyHash(jira.publicCommentBody(suggestion.issueKey(), commentId))))
      throw new IllegalArgumentException("کامنت متناظر قابل تأیید نیست.");
    db.update(
        "UPDATE jira_training_delivery SET state='SENT',public_comment_id=? WHERE issue_id=? AND"
            + " rule_id=? AND state='POSTING'",
        commentId,
        issueId,
        suggestion.ruleId());
    return syncDelivery(username, id, issueId, suggestion);
  }

  public void dismiss(String username, String id) {
    if (db.update(
            "UPDATE jira_training_suggestions SET state='DISMISSED' WHERE username=? AND id=? AND"
                + " state IN ('NEW','REJECTED')",
            username,
            id)
        != 1) throw new IllegalArgumentException("پیشنهاد قابل رد کردن نیست.");
  }

  private Suggestion owned(String username, String id) {
    return db
        .query(
            "SELECT s.*,r.source_key,r.source_quote FROM jira_training_suggestions s JOIN"
                + " jira_training_rules r ON r.id=s.rule_id WHERE s.id=? AND s.username=?",
            (row, index) ->
                new Suggestion(
                    row.getString("id"),
                    row.getString("issue_key"),
                    row.getString("rule_id"),
                    row.getString("body"),
                    row.getString("body_hash"),
                    row.getString("state"),
                    row.getBoolean("internal_recorded"),
                    row.getString("source_key"),
                    row.getString("source_quote")),
            id,
            username)
        .stream()
        .findFirst()
        .orElseThrow(
            () -> new IllegalArgumentException("پیشنهاد پیدا نشد یا متعلق به کارشناس دیگری است."));
  }
}
