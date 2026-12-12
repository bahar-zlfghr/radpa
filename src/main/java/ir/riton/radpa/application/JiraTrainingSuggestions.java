package ir.riton.radpa.application;

import static ir.riton.radpa.application.JiraDeliveryDiagnostics.Operation.*;
import static ir.riton.radpa.application.JiraDeliveryDiagnostics.report;

import ir.riton.radpa.application.port.DeliveryExecutor;
import ir.riton.radpa.application.port.JiraTrainingGateway;
import ir.riton.radpa.domain.DeliveryResult.*;
import ir.riton.radpa.domain.TrainingDeliveryState;
import ir.riton.radpa.domain.TrainingRule;
import ir.riton.radpa.domain.TrainingSuggestion;
import ir.riton.radpa.domain.TrainingSuggestionState;
import ir.riton.radpa.integration.jira.*;
import ir.riton.radpa.persistence.TicketRepository;
import ir.riton.radpa.persistence.TrainingSuggestionRepository;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public final class JiraTrainingSuggestions {
  private final DeliveryExecutor deliveries;
  private final TrainingSuggestionRepository repository;
  private final JiraTrainingRules rules;
  private final JiraAssistancePolicies policies;
  private final TicketRepository tickets;
  private final RadpaService service;

  public JiraTrainingSuggestions(
      TrainingSuggestionRepository repository,
      JiraTrainingRules rules,
      JiraAssistancePolicies policies,
      TicketRepository tickets,
      RadpaService service,
      DeliveryExecutor deliveries) {
    this.deliveries = deliveries;
    this.repository = repository;
    this.rules = rules;
    this.policies = policies;
    this.tickets = tickets;
    this.service = service;
  }

  public List<TrainingSuggestion> list(String username) {
    return repository.list(username);
  }

  public List<TrainingSuggestion> evaluate(JiraTrainingGateway jira, String username, String key) {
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
    if (matched.stream().map(TrainingRule::guidance).distinct().count() != 1)
      throw new IllegalArgumentException("راهنماهای آموزشی متعارض‌اند؛ تصمیم با کارشناس است.");
    var rule = matched.getFirst();
    var policy = policies.get(username);
    String body = policy.trainingTemplate().replace("{guidance}", rule.guidance());
    if (body.length() > 4000)
      throw new IllegalArgumentException("پیام آموزشی بیش از حد طولانی است.");
    String id =
        repository
            .findId(issue.id(), rule.id(), username)
            .orElseGet(() -> JiraContent.bodyHash(issue.id() + "|" + rule.id() + "|" + username));
    repository.saveDraft(
        id,
        username,
        issue.id(),
        key,
        rule.id(),
        JiraContent.fingerprint(issue),
        body,
        JiraContent.bodyHash(body));
    if (policy.trainingMode() == JiraAssistancePolicies.Mode.AUTOMATIC && !local.humanStarted)
      approve(jira, username, id, JiraContent.bodyHash(body));
    return list(username);
  }

  public TrainingSuggestion approve(
      JiraTrainingGateway jira, String username, String id, String expectedBodyHash) {
    var suggestion = owned(username, id);
    if (!suggestion.bodyHash().equals(expectedBodyHash))
      throw new IllegalArgumentException("پیش‌نویس تغییر کرده است؛ دوباره آن را بخوانید.");
    if (suggestion.state() != TrainingSuggestionState.NEW
        && suggestion.state() != TrainingSuggestionState.REJECTED) return suggestion;
    var issue = jira.readForIntake(suggestion.issueKey(), true);
    String saved = repository.contentHash(id);
    if (!JiraContent.fingerprint(issue).equals(saved))
      throw new IllegalArgumentException("تیکت تغییر کرده است؛ دوباره بررسی کنید.");
    var matching = rules.matching(jira, issue);
    if (matching.stream().noneMatch(r -> r.id().equals(suggestion.ruleId()))
        || matching.stream().map(TrainingRule::guidance).distinct().count() != 1)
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
    repository.markInternal(id);
    if (!policies.get(username).trainingPublic()) {
      repository.recordInternal(username, id);
      return owned(username, id);
    }
    int claimed = repository.claimDelivery(issue.id(), suggestion.ruleId(), suggestion.bodyHash());
    if (claimed == 1) {
      var result =
          deliveries.execute(
              issue.id() + ":" + suggestion.ruleId(),
              () ->
                  jira.publishCustomerMessage(suggestion.issueKey(), suggestion.body())
                      ? Boolean.TRUE
                      : null);
      if (result instanceof Confirmed<?>)
        repository.deliveryState(issue.id(), suggestion.ruleId(), TrainingDeliveryState.SENT);
      else {
        report(TRAINING_PUBLIC_MESSAGE, result);
        if (result instanceof Rejected<?>)
          repository.deliveryState(issue.id(), suggestion.ruleId(), TrainingDeliveryState.REJECTED);
      }
    }
    return syncDelivery(username, id, issue.id(), suggestion);
  }

  private TrainingSuggestion syncDelivery(
      String username, String id, String issueId, TrainingSuggestion suggestion) {
    var receipt = repository.delivery(issueId, suggestion.ruleId()).orElseThrow();
    if (!suggestion.bodyHash().equals(receipt.bodyHash()))
      throw new IllegalArgumentException(
          "پیام دیگری برای این راهنما ارسال شده یا در انتظار تعیین نتیجه است؛ ارسال دوباره مجاز"
              + " نیست.");
    repository.setState(TrainingSuggestionState.valueOf(receipt.state().name()), id, username);
    return owned(username, id);
  }

  public TrainingSuggestion reconcile(
      JiraTrainingGateway jira, String username, String id, String commentId) {
    var suggestion = owned(username, id);
    String issueId = repository.issueId(id);
    var receipt =
        repository
            .delivery(issueId, suggestion.ruleId())
            .orElseThrow(() -> new IllegalArgumentException("رسید ارسال پیدا نشد."));
    if (receipt.state() == TrainingDeliveryState.SENT)
      return syncDelivery(username, id, issueId, suggestion);
    if (receipt.state() != TrainingDeliveryState.POSTING
        || receipt.updatedAt() > System.currentTimeMillis() - 60_000
        || !suggestion.bodyHash().equals(receipt.bodyHash())
        || !suggestion
            .bodyHash()
            .equals(JiraContent.bodyHash(jira.publicCommentBody(suggestion.issueKey(), commentId))))
      throw new IllegalArgumentException("کامنت متناظر قابل تأیید نیست.");
    repository.reconcileDelivery(commentId, issueId, suggestion.ruleId());
    return syncDelivery(username, id, issueId, suggestion);
  }

  public void dismiss(String username, String id) {
    repository.dismiss(username, id);
  }

  private TrainingSuggestion owned(String username, String id) {
    return repository.owned(username, id);
  }
}
