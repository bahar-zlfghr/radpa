package ir.riton.radpa.application;

import static ir.riton.radpa.application.JiraDeliveryDiagnostics.Operation.*;
import static ir.riton.radpa.application.JiraDeliveryDiagnostics.report;

import ir.riton.radpa.application.port.DeliveryExecutor;
import ir.riton.radpa.application.port.JiraImprovementGateway;
import ir.riton.radpa.application.port.JiraImprovementGateway.RecurringSource;
import ir.riton.radpa.domain.DeliveryResult.*;
import ir.riton.radpa.domain.RecurringProposal;
import ir.riton.radpa.domain.RecurringProposal.Source;
import ir.riton.radpa.domain.RecurringProposalState;
import ir.riton.radpa.domain.Workflow;
import ir.riton.radpa.integration.jira.JiraContent;
import ir.riton.radpa.persistence.RecurringProposalRepository;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public final class JiraRecurringProposals {
  private final DeliveryExecutor deliveries;
  private final RecurringProposalRepository repository;
  private final JiraAssistancePolicies policies;
  private final JiraIssueLinks links;

  public JiraRecurringProposals(
      RecurringProposalRepository repository,
      JiraAssistancePolicies policies,
      JiraIssueLinks links,
      DeliveryExecutor deliveries) {
    this.deliveries = deliveries;
    this.repository = repository;
    this.policies = policies;
    this.links = links;
  }

  public List<RecurringProposal> list(String username) {
    return repository.list(username);
  }

  public record Explanation(
      List<RecurringSource> sources,
      List<String> commonWords,
      double minimumSimilarity,
      double threshold,
      int minimumOccurrences,
      int windowDays,
      int unavailableSources,
      boolean eligible) {}

  public Explanation explain(JiraImprovementGateway jira, String username, String id) {
    var proposal =
        list(username).stream()
            .filter(p -> p.id().equals(id))
            .findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "پیشنهاد پیدا نشد."));
    var policy = policies.get(username);
    var sources =
        jira.recurringSources(policy.windowDays()).stream()
            .filter(s -> proposal.sources().stream().anyMatch(ref -> ref.id().equals(s.id())))
            .toList();
    var common = new TreeSet<String>();
    double minimum = 0;
    if (!sources.isEmpty()) {
      common.addAll(Workflow.tokens(sources.getFirst().title()));
      sources.forEach(s -> common.retainAll(Workflow.tokens(s.title())));
      minimum = sources.size() > 1 ? 1 : 0;
      for (int i = 0; i < sources.size(); i++)
        for (int j = i + 1; j < sources.size(); j++)
          minimum =
              Math.min(
                  minimum,
                  similarity(
                      Workflow.tokens(sources.get(i).title()),
                      Workflow.tokens(sources.get(j).title())));
    }
    var groups = groups(sources, policy.similarity());
    boolean eligible =
        sources.size() == proposal.sources().size()
            && sources.stream().allMatch(s -> s.product().equals(proposal.product()))
            && sources.size() >= policy.minimumOccurrences()
            && groups.size() == 1
            && groups.getFirst().size() == sources.size();
    return new Explanation(
        sources,
        List.copyOf(common),
        minimum,
        policy.similarity(),
        policy.minimumOccurrences(),
        policy.windowDays(),
        proposal.sources().size() - sources.size(),
        eligible);
  }

  public List<RecurringProposal> scan(JiraImprovementGateway jira, String username) {
    var policy = policies.get(username);
    for (var cluster : groups(jira.recurringSources(policy.windowDays()), policy.similarity())) {
      if (cluster.size() < policy.minimumOccurrences()) continue;
      var first = cluster.getFirst();
      String scope = JiraContent.bodyHash(scope(first));
      var refs = cluster.stream().map(s -> new Source(s.id(), s.key())).toList();
      var shared = repository.shared(scope);
      var byId = new LinkedHashMap<String, RecurringProposal>();
      shared.stream()
          .filter(p -> p.sources().stream().anyMatch(refs::contains))
          .forEach(p -> byId.putIfAbsent(p.id(), p));
      var existing = List.copyOf(byId.values());
      if (existing.size() > 1) continue; // Never merge distinct analyst-reviewed groups implicitly.
      String id =
          existing.isEmpty()
              ? JiraContent.bodyHash(scope + "|" + first.id())
              : existing.getFirst().id();
      var merged = new LinkedHashSet<Source>();
      list(username).stream()
          .filter(p -> p.id().equals(id))
          .findFirst()
          .ifPresent(p -> merged.addAll(p.sources()));
      merged.addAll(refs);
      repository.saveDraft(id, username, scope, first.product(), List.copyOf(merged));
    }
    if (policy.improvementMode() == JiraAssistancePolicies.Mode.AUTOMATIC)
      for (var proposal : list(username))
        if (proposal.state() != RecurringProposalState.DISMISSED)
          approve(jira, username, proposal.id());
    return list(username);
  }

  public RecurringProposal approve(JiraImprovementGateway jira, String username, String id) {
    var p = list(username).stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow();
    if (p.state() == RecurringProposalState.DISMISSED)
      throw new IllegalArgumentException("پیشنهاد رد شده است.");
    var policy = policies.get(username);
    if (policy.improvementProject().isBlank())
      throw new IllegalArgumentException("پروژه مقصد تسک بهبود را در تنظیمات وارد کنید.");
    String label = "radpa-recurring-" + id.substring(0, 24);
    var receipt = repository.receipt(id);
    if (receipt.isPresent() && !policy.improvementProject().equals(receipt.get().projectKey()))
      throw new IllegalArgumentException(
          "پروژهٔ مقصد این گروه قبلاً ثبت شده است؛ تغییر آن نیاز به تعیین تکلیف دارد.");
    String key = p.jiraKey();
    if (key == null && receipt.isPresent()) key = receipt.get().jiraKey();
    if (key == null) key = jira.findIssueByLabel(policy.improvementProject(), label);
    if (key == null) {
      var fresh = jira.recurringSources(policy.windowDays());
      var matching =
          fresh.stream()
              .filter(s -> p.sources().stream().anyMatch(ref -> ref.id().equals(s.id())))
              .filter(s -> s.product().equals(p.product()))
              .toList();
      var valid =
          groups(matching, policy.similarity()).stream()
              .filter(g -> g.size() >= policy.minimumOccurrences())
              .toList();
      if (valid.size() != 1 || valid.getFirst().size() != matching.size())
        throw new IllegalArgumentException(
            "شواهد پیشنهاد تغییر کرده یا کافی نیست؛ جست‌وجو را دوباره اجرا کنید.");
      int claimed = repository.claimCreation(id, policy.improvementProject(), username);
      repository.markCreating(username, id);
      if (claimed == 0)
        return list(username).stream()
            .filter(row -> row.id().equals(id))
            .findFirst()
            .orElseThrow(); // A CREATING outcome is reconciled, never blindly retried.
      var result =
          deliveries.execute(
              id,
              () ->
                  jira.createImprovement(
                      policy.improvementProject(),
                      policy.improvementType(),
                      p.product(),
                      p.sources().stream().map(Source::key).toList(),
                      label));
      if (result instanceof Confirmed<String> confirmed) {
        key = confirmed.value();
      } else {
        report(IMPROVEMENT_CREATE, result);
        if (result instanceof Rejected<?>) {
          repository.rejectCreation(username, id);
        }
        return list(username).stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow();
      }
    }
    repository.completeCreation(key, username, id);
    boolean internal = true, linked = true;
    var target = jira.readForIntake(key);
    for (var source : p.sources()) {
      linked &= links.ensure(jira, key, target.id(), source.key(), username);
      String improvementKey = key;
      var note =
          deliveries.execute(
              id + ":" + source.id(),
              () -> {
                jira.publishReviewNote(
                    source.key(),
                    "[RADPA-IMPROVEMENT:" + id + "]",
                    "بررسی شباهت گزارش‌ها در محصول "
                        + p.product()
                        + "؛ علت مشترک اثبات نشده است. تسک پیشنهادی: "
                        + improvementKey);
                return Boolean.TRUE;
              });
      if (!(note instanceof Confirmed<?>)) {
        report(IMPROVEMENT_INTERNAL_NOTE, note);
        internal = false;
      }
    }
    repository.recordResults(internal, linked, username, id);
    return list(username).stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow();
  }

  public void dismiss(String username, String id) {
    repository.dismiss(username, id);
  }

  public static List<List<RecurringSource>> groups(List<RecurringSource> input, double threshold) {
    var clusters = new ArrayList<List<RecurringSource>>();
    for (var source : input.stream().sorted(Comparator.comparing(RecurringSource::id)).toList()) {
      var words = Workflow.tokens(source.title());
      if (words.size() < 3 || source.product().isBlank()) continue;
      var cluster =
          clusters.stream()
              .filter(c -> scope(c.getFirst()).equals(scope(source)))
              .filter(
                  c ->
                      c.stream()
                          .allMatch(
                              other -> similar(words, Workflow.tokens(other.title()), threshold)))
              .findFirst()
              .orElse(null);
      if (cluster == null) {
        cluster = new ArrayList<>();
        clusters.add(cluster);
      }
      cluster.add(source);
    }
    return clusters;
  }

  private static String scope(RecurringSource s) {
    return s.project() + "|" + s.product() + "|" + s.customers();
  }

  private static boolean similar(Set<String> a, Set<String> b, double threshold) {
    var overlap = new HashSet<>(a);
    overlap.retainAll(b);
    return overlap.size() >= 3 && similarity(a, b) >= threshold;
  }

  private static double similarity(Set<String> a, Set<String> b) {
    var union = new HashSet<>(a);
    union.addAll(b);
    var overlap = new HashSet<>(a);
    overlap.retainAll(b);
    return union.isEmpty() ? 0 : (double) overlap.size() / union.size();
  }
}
