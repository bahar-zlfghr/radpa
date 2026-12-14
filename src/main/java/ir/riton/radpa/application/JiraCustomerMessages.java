package ir.riton.radpa.application;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraReview;

import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import ir.riton.radpa.integration.jira.JiraIntakeReader;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Service
public final class JiraCustomerMessages {
  public static final int MAX_MESSAGE_LENGTH = 4000;
  private static final long TRANSITION_LEASE_MS = 60_000;
  private final JdbcTemplate db;
  private final String acknowledgementStatus;
  private final String clarificationStatus;

  public JiraCustomerMessages(JdbcTemplate db,
      @Value("${radpa.jira.review.acknowledgement-status}") String acknowledgementStatus,
      @Value("${radpa.jira.review.clarification-status}") String clarificationStatus) {
    this.db = db;
    this.acknowledgementStatus = acknowledgementStatus.strip();
    this.clarificationStatus = clarificationStatus.strip();
  }

  public Preferences preferences(String username) {
    return db.query("""
        SELECT acknowledgement_mode, acknowledgement_template, clarification_mode, clarification_template
        FROM jira_customer_message_preferences WHERE username = ?
        """, (row, index) -> new Preferences(
            new Policy(Mode.valueOf(row.getString(1)), row.getString(2)),
            new Policy(Mode.valueOf(row.getString(3)), row.getString(4))), username).stream().findFirst()
        .orElseGet(() -> new Preferences(new Policy(Mode.MANUAL, jiraReview("acknowledgementTemplate")),
            new Policy(Mode.MANUAL, jiraReview("clarificationTemplate"))));
  }

  public Preferences savePreferences(String username, Preferences preferences) {
    var acknowledgement = normalize(preferences == null ? null : preferences.acknowledgement(), false);
    var clarification = normalize(preferences == null ? null : preferences.clarification(), true);
    db.update("""
        INSERT INTO jira_customer_message_preferences VALUES (?, ?, ?, ?, ?)
        ON CONFLICT (username) DO UPDATE SET acknowledgement_mode = excluded.acknowledgement_mode,
          acknowledgement_template = excluded.acknowledgement_template,
          clarification_mode = excluded.clarification_mode, clarification_template = excluded.clarification_template
        """, username, acknowledgement.mode().name(), acknowledgement.template(), clarification.mode().name(),
        clarification.template());
    return new Preferences(acknowledgement, clarification);
  }

  private static Policy normalize(Policy policy, boolean clarification) {
    if (policy == null || policy.mode() == null) throw invalid("invalidMessageTemplate");
    var template = normalizeBody(policy.template(), "invalidMessageTemplate");
    if (clarification && !template.contains("{question}")) throw invalid("missingQuestion");
    return new Policy(policy.mode(), template);
  }

  public Draft draft(String username, JiraTicketReview.Analysis analysis) {
    var issue = analysis.source();
    if (issue.closed() || !JiraIntakeReader.supportsCustomerMessaging(issue.projectType())) return null;
    boolean acknowledged = Boolean.TRUE.equals(db.queryForObject("""
        SELECT COUNT(*) > 0 FROM jira_customer_message_delivery
        WHERE issue_id = ? AND kind = 'ACKNOWLEDGEMENT' AND status = 'COMPLETE'
        """, Boolean.class, issue.id()));
    if (acknowledged && analysis.readiness() != JiraTicketReview.Readiness.INCOMPLETE) return null;
    var kind = acknowledged ? Kind.CLARIFICATION : Kind.ACKNOWLEDGEMENT;
    var preferences = preferences(username);
    var policy = kind == Kind.CLARIFICATION ? preferences.clarification() : preferences.acknowledgement();
    var observedReply = latestReply(issue);
    var replyId = kind == Kind.CLARIFICATION ? ir.riton.radpa.integration.jira.JiraContent.fingerprint(issue) : "";
    var target = kind == Kind.CLARIFICATION ? clarificationStatus : acknowledgementStatus;
    var body = kind == Kind.CLARIFICATION ? policy.template().replace("{question}", analysis.followUp()) : policy.template();
    return new Draft(UUID.randomUUID().toString(), new DeliveryKey(issue.id(), kind, replyId),
        observedReply, target, body, policy.mode(), ir.riton.radpa.integration.jira.JiraContent.fingerprint(issue));
  }

  public Message current(String issueId, Draft draft) {
    var unfinished = db.query("""
        SELECT kind, status, target_status FROM jira_customer_message_delivery
        WHERE issue_id = ? AND status IN ('POSTING', 'SENT', 'TRANSITIONING')
        ORDER BY updated_at DESC, kind, reply_id LIMIT 1
        """, (row, index) -> new Message(Kind.valueOf(row.getString(1)), Status.valueOf(row.getString(2)),
        row.getString(3), null, null), issueId).stream().findFirst().orElse(null);
    if (unfinished != null) return unfinished;
    if (draft != null && issueId.equals(draft.key().issueId())) {
      var delivery = delivery(draft.key());
      if (delivery != null && delivery.status() == Status.COMPLETE) return delivery;
      return new Message(draft.key().kind(), delivery == null ? Status.DRAFT : delivery.status(), draft.target(),
          draft.token(), draft.body());
    }
    return db.query("""
        SELECT kind, status, target_status FROM jira_customer_message_delivery
        WHERE issue_id = ? AND status = 'COMPLETE' ORDER BY updated_at DESC, kind, reply_id LIMIT 1
        """, (row, index) -> new Message(Kind.valueOf(row.getString(1)), Status.valueOf(row.getString(2)),
        row.getString(3), null, null), issueId).stream().findFirst().orElse(null);
  }

  public Message send(AtlassianJiraReader jira, String issueKey, Draft draft, boolean automatic, String body) {
    var key = draft.key();
    if (automatic && draft.mode() != Mode.AUTOMATIC) throw invalid("staleDraft");
    var existing = current(key.issueId(), draft);
    if (existing.status() != Status.DRAFT && existing.status() != Status.REJECTED) return existing;
    var outgoing = normalizeBody(body, "invalidMessage");
    if (draft.target().isBlank()) throw invalid("missingTarget");
    jira.requireWritable(issueKey, key.issueId());
    var issue = jira.reviewIssue(issueKey).issue();
    if (!key.issueId().equals(issue.id()) || issue.closed() || !JiraIntakeReader.supportsCustomerMessaging(issue.projectType())
        || !draft.contentHash().equals(ir.riton.radpa.integration.jira.JiraContent.fingerprint(issue))) throw invalid("staleDraft");
    // The database claim happens before the public POST. An interrupted or ambiguous POST is never resent.
    int claimed;
    try {
      claimed = db.update("""
          INSERT INTO jira_customer_message_delivery
            (issue_id, kind, reply_id, status, target_status, updated_at, active_issue_id, body_hash, source_hash)
          VALUES (?, ?, ?, 'POSTING', ?, ?, ?, ?, ?)
          ON CONFLICT (issue_id, kind, reply_id) DO UPDATE SET status = 'POSTING',
            target_status = excluded.target_status, updated_at = excluded.updated_at,
            active_issue_id = excluded.active_issue_id, body_hash = excluded.body_hash, source_hash = excluded.source_hash
          WHERE jira_customer_message_delivery.status = 'REJECTED'
          """, key.issueId(), key.kind().name(), key.replyId(), draft.target(), System.currentTimeMillis(), key.issueId(), ir.riton.radpa.integration.jira.JiraContent.bodyHash(outgoing), draft.contentHash());
    } catch (DataIntegrityViolationException conflict) {
      var concurrent = current(key.issueId(), draft);
      if (concurrent.token() == null) return concurrent;
      throw conflict;
    }
    if (claimed == 0) return current(key.issueId(), draft);
    try {
      if (!jira.publishCustomerMessage(issueKey, outgoing)) return delivery(key);
    } catch (ResponseStatusException notPosted) {
      update(key, Status.POSTING, Status.REJECTED);
      throw notPosted;
    } catch (RestClientResponseException error) {
      if (error.getStatusCode().is4xxClientError() && error.getStatusCode().value() != 408) {
        update(key, Status.POSTING, Status.REJECTED);
      }
      return current(key.issueId(), draft);
    } catch (RestClientException error) {
      return delivery(key);
    }
    update(key, Status.POSTING, Status.SENT);
    return transition(jira, issueKey, key, draft.target());
  }

  /** Resolve an ambiguous POST without ever reposting it. Only a verified comment may become SENT. */
  public Message reconcile(AtlassianJiraReader jira, RadpaService.JiraReference reference,
      String username, String commentId, boolean abandon) {
    jira.customerMessageIssue(reference.key(), reference.issueId());
    var rows = db.query("""
        SELECT kind, reply_id, body_hash FROM jira_customer_message_delivery
        WHERE issue_id = ? AND status = 'POSTING' AND updated_at < ?
        """, (row, index) -> new Uncertain(new DeliveryKey(reference.issueId(),
        Kind.valueOf(row.getString(1)), row.getString(2)), row.getString(3)),
        reference.issueId(), System.currentTimeMillis() - TRANSITION_LEASE_MS);
    if (rows.size() != 1) throw invalid("staleDraft");
    var pending = rows.getFirst();
    if (!abandon) {
      var actual = ir.riton.radpa.integration.jira.JiraContent.bodyHash(
          jira.publicCommentBody(reference.key(), commentId));
      if (pending.bodyHash() == null || !pending.bodyHash().equals(actual)) throw invalid("staleDraft");
    }
    db.update("""
        UPDATE jira_customer_message_delivery SET status = ?, active_issue_id = ?,
          reconciled_by = ?, reconciled_comment_id = ?, updated_at = ?, posted_at = COALESCE(posted_at, ?)
        WHERE issue_id = ? AND kind = ? AND reply_id = ? AND status = 'POSTING'
        """, abandon ? "ABANDONED" : "SENT", abandon ? null : reference.issueId(), username,
        abandon ? null : commentId, System.currentTimeMillis(), System.currentTimeMillis(), reference.issueId(),
        pending.key().kind().name(), pending.key().replyId());
    return delivery(pending.key());
  }

  private record Uncertain(DeliveryKey key, String bodyHash) {}

  public Message retryTransition(AtlassianJiraReader jira, RadpaService.JiraReference reference) {
    jira.customerMessageIssue(reference.key(), reference.issueId());
    var pending = db.query("""
        SELECT kind, reply_id, target_status FROM jira_customer_message_delivery
        WHERE issue_id = ? AND status IN ('SENT', 'TRANSITIONING') ORDER BY updated_at DESC, kind, reply_id LIMIT 1
        """, (row, index) -> new Pending(new DeliveryKey(reference.issueId(), Kind.valueOf(row.getString(1)),
        row.getString(2)), row.getString(3)), reference.issueId()).stream().findFirst().orElse(null);
    return pending == null ? current(reference.issueId(), null)
        : transition(jira, reference.key(), pending.key(), pending.target());
  }

  private Message transition(AtlassianJiraReader jira, String issueKey, DeliveryKey key, String target) {
    long now = System.currentTimeMillis();
    int claimed = db.update("""
        UPDATE jira_customer_message_delivery SET status = 'TRANSITIONING', updated_at = ?
        WHERE issue_id = ? AND kind = ? AND reply_id = ?
          AND (status = 'SENT' OR (status = 'TRANSITIONING' AND updated_at < ?))
        """, now, key.issueId(), key.kind().name(), key.replyId(), now - TRANSITION_LEASE_MS);
    if (claimed == 0) return delivery(key);
    try {
      jira.transitionCustomerMessage(issueKey, key.issueId(), target);
      update(key, Status.TRANSITIONING, Status.COMPLETE);
    } catch (RestClientException | ResponseStatusException failure) {
      update(key, Status.TRANSITIONING, Status.SENT);
    }
    return delivery(key);
  }

  private Message delivery(DeliveryKey key) {
    return db.query("""
        SELECT status, target_status FROM jira_customer_message_delivery WHERE issue_id = ? AND kind = ? AND reply_id = ?
        """, (row, index) -> new Message(key.kind(), Status.valueOf(row.getString(1)), row.getString(2), null, null),
        key.issueId(), key.kind().name(), key.replyId()).stream().findFirst().orElse(null);
  }

  private void update(DeliveryKey key, Status from, Status to) {
    db.update("""
        UPDATE jira_customer_message_delivery SET status = ?, updated_at = ?, active_issue_id = ?,
          posted_at = CASE WHEN ? = 'SENT' THEN COALESCE(posted_at, ?) ELSE posted_at END
        WHERE issue_id = ? AND kind = ? AND reply_id = ? AND status = ?
        """, to.name(), System.currentTimeMillis(), active(to) ? key.issueId() : null, to.name(), System.currentTimeMillis(),
        key.issueId(), key.kind().name(), key.replyId(), from.name());
  }

  public WaitReceipt latestClarification(String issueId) {
    return db.query("""
        SELECT source_hash, posted_at FROM jira_customer_message_delivery
        WHERE issue_id = ? AND kind = 'CLARIFICATION' AND posted_at IS NOT NULL
          AND status IN ('SENT', 'TRANSITIONING', 'COMPLETE')
        ORDER BY posted_at DESC LIMIT 1
        """, (row, index) -> new WaitReceipt(row.getString(1), row.getLong(2)), issueId)
        .stream().findFirst().orElse(null);
  }

  public record WaitReceipt(String contentHash, long postedAt) {}

  private static boolean active(Status status) {
    return status == Status.POSTING || status == Status.SENT || status == Status.TRANSITIONING;
  }

  private static String latestReply(IntakeIssue issue) {
    return issue.replies().isEmpty() ? "" : issue.replies().getLast().id();
  }

  private static String normalizeBody(String text, String error) {
    if (text == null || text.isBlank() || text.strip().length() > MAX_MESSAGE_LENGTH) throw invalid(error);
    return text.strip();
  }

  private static ResponseStatusException invalid(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, jiraReview(message));
  }

  public enum Kind { ACKNOWLEDGEMENT, CLARIFICATION }
  public enum Mode { MANUAL, AUTOMATIC }
  public enum Status { DRAFT, REJECTED, POSTING, SENT, TRANSITIONING, COMPLETE, ABANDONED }
  public record Policy(Mode mode, String template) {}
  public record Preferences(Policy acknowledgement, Policy clarification) {}
  public record Message(Kind kind, Status status, String target, String token, String body) {}
  public record Draft(String token, DeliveryKey key, String observedReply, String target, String body, Mode mode, String contentHash) {}
  public record DeliveryKey(String issueId, Kind kind, String replyId) {}
  private record Pending(DeliveryKey key, String target) {}
}
