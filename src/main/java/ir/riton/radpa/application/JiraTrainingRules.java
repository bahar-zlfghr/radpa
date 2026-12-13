package ir.riton.radpa.application;

import ir.riton.radpa.application.port.JiraEvidenceGateway;
import ir.riton.radpa.domain.TrainingRule;
import ir.riton.radpa.domain.Workflow;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.persistence.TrainingRuleRepository;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public final class JiraTrainingRules {
  public record Input(
      String product, List<String> terms, String sourceKey, String sourceQuote, String guidance) {}

  private final TrainingRuleRepository repository;

  public JiraTrainingRules(TrainingRuleRepository repository) {
    this.repository = repository;
  }

  public record Passage(String label, String text) {}

  public record Evidence(String product, List<Passage> passages) {}

  public Evidence evidence(JiraEvidenceGateway jira, String key) {
    if (key == null || !key.matches("[A-Z][A-Z0-9_]{0,62}-[0-9]{1,20}"))
      throw new IllegalArgumentException("کلید تیکت معتبر نیست.");
    var source = jira.reviewIssue(key);
    var passages = new ArrayList<Passage>();
    passages.add(new Passage("عنوان تیکت", source.issue().summary().title()));
    passages.add(new Passage("شرح تیکت", source.issue().description()));
    for (int i = 0; i < source.comments().size(); i++) {
      var comment = source.comments().get(i);
      if (!comment.startsWith("[RADPA-"))
        passages.add(new Passage("کامنت " + (i + 1), comment));
    }
    return new Evidence(source.issue().summary().product(),
        passages.stream().filter(p -> p.text() != null && !p.text().isBlank()).toList());
  }

  public List<TrainingRule> all() {
    return repository.all();
  }

  public TrainingRule approve(JiraEvidenceGateway jira, String actor, Input input) {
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
        new TrainingRule(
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
    repository.save(rule);
    return rule;
  }

  public void revoke(String id) {
    repository.revoke(id);
  }

  public List<TrainingRule> matching(JiraEvidenceGateway jira, IntakeIssue issue) {
    String text = Workflow.normalize(issue.summary().title() + " " + issue.description());
    return all().stream()
        .filter(TrainingRule::active)
        .filter(r -> r.product().equals(issue.summary().product()))
        .filter(r -> r.terms().stream().allMatch(t -> text.contains(Workflow.normalize(t))))
        .filter(r -> evidenceVisible(jira, r))
        .toList();
  }

  public List<TrainingRule> visible(JiraEvidenceGateway jira) {
    return all().stream().filter(r -> evidenceVisible(jira, r)).toList();
  }

  private boolean evidenceVisible(JiraEvidenceGateway jira, TrainingRule rule) {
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
}
