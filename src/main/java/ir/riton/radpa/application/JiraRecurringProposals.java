package ir.riton.radpa.application;

import static ir.riton.radpa.application.JiraDeliveryDiagnostics.Operation.*;
import static ir.riton.radpa.application.JiraDeliveryDiagnostics.report;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.application.port.DeliveryExecutor;
import ir.riton.radpa.application.port.JiraImprovementGateway;
import ir.riton.radpa.application.port.JiraImprovementGateway.RecurringSource;
import ir.riton.radpa.domain.DeliveryResult.*;
import ir.riton.radpa.domain.Workflow;
import ir.riton.radpa.integration.jira.JiraContent;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public final class JiraRecurringProposals {
  public record Source(String id, String key) {}

  public record Proposal(
      String id,
      String product,
      List<Source> sources,
      String state,
      String jiraKey,
      boolean internalRecorded,
      boolean linksRecorded) {}

  private final DeliveryExecutor deliveries;
  private final JdbcTemplate db;
  private final ObjectMapper json;
  private final JiraAssistancePolicies policies;
  private final JiraIssueLinks links;

  public JiraRecurringProposals(
      JdbcTemplate db,
      ObjectMapper json,
      JiraAssistancePolicies policies,
      JiraIssueLinks links,
      DeliveryExecutor deliveries) {
    this.deliveries = deliveries;
    this.db = db;
    this.json = json;
    this.policies = policies;
    this.links = links;
  }

  public List<Proposal> list(String username) {
    return db.query(
        "SELECT id,product,sources,state,jira_key,internal_recorded,links_recorded FROM"
            + " jira_recurring_proposals WHERE username=? ORDER BY updated_at DESC",
        (row, index) ->
            new Proposal(
                row.getString(1),
                row.getString(2),
                parse(row.getString(3)),
                row.getString(4),
                row.getString(5),
                row.getBoolean(6),
                row.getBoolean(7)),
        username);
  }

  public List<Proposal> scan(JiraImprovementGateway jira, String username) {
    var policy = policies.get(username);
    for (var cluster : groups(jira.recurringSources(policy.windowDays()), policy.similarity())) {
      if (cluster.size() < policy.minimumOccurrences()) continue;
      var first = cluster.getFirst();
      String scope = JiraContent.bodyHash(scope(first));
      var refs = cluster.stream().map(s -> new Source(s.id(), s.key())).toList();
      var shared =
          db.query(
              "SELECT id,product,sources,state,jira_key,internal_recorded,links_recorded FROM"
                  + " jira_recurring_proposals WHERE scope_hash=?",
              (row, index) ->
                  new Proposal(
                      row.getString(1),
                      row.getString(2),
                      parse(row.getString(3)),
                      row.getString(4),
                      row.getString(5),
                      row.getBoolean(6),
                      row.getBoolean(7)),
              scope);
      var byId = new LinkedHashMap<String, Proposal>();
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
          first.product(),
          serialize(List.copyOf(merged)),
          System.currentTimeMillis());
    }
    if (policy.improvementMode() == JiraAssistancePolicies.Mode.AUTOMATIC)
      for (var proposal : list(username))
        if (!"DISMISSED".equals(proposal.state())) approve(jira, username, proposal.id());
    return list(username);
  }

  public Proposal approve(JiraImprovementGateway jira, String username, String id) {
    var p = list(username).stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow();
    if ("DISMISSED".equals(p.state())) throw new IllegalArgumentException("پیشنهاد رد شده است.");
    var policy = policies.get(username);
    if (policy.improvementProject().isBlank())
      throw new IllegalArgumentException("پروژه مقصد تسک بهبود را در تنظیمات وارد کنید.");
    String label = "radpa-recurring-" + id.substring(0, 24);
    var receipts =
        db.queryForList(
            "SELECT project_key,jira_key FROM jira_improvement_delivery WHERE id=?", id);
    if (!receipts.isEmpty()
        && !policy.improvementProject().equals(receipts.getFirst().get("project_key")))
      throw new IllegalArgumentException(
          "پروژهٔ مقصد این گروه قبلاً ثبت شده است؛ تغییر آن نیاز به تعیین تکلیف دارد.");
    String key = p.jiraKey();
    if (key == null && !receipts.isEmpty()) key = (String) receipts.getFirst().get("jira_key");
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
      int claimed =
          db.update(
              "INSERT INTO jira_improvement_delivery(id,state,project_key,created_by) VALUES"
                  + " (?,'CREATING',?,?) ON CONFLICT(id) DO UPDATE SET state='CREATING' WHERE"
                  + " jira_improvement_delivery.state='REJECTED'",
              id,
              policy.improvementProject(),
              username);
      db.update(
          "UPDATE jira_recurring_proposals SET state='CREATING',updated_at=? WHERE username=? AND"
              + " id=?",
          System.currentTimeMillis(),
          username,
          id);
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
          db.update(
              "UPDATE jira_recurring_proposals SET state='REJECTED' WHERE username=? AND id=?",
              username,
              id);
          db.update("UPDATE jira_improvement_delivery SET state='REJECTED' WHERE id=?", id);
        }
        return list(username).stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow();
      }
    }
    db.update(
        "UPDATE jira_improvement_delivery SET state='CREATED',jira_key=? WHERE id=?", key, id);
    db.update(
        "UPDATE jira_recurring_proposals SET jira_key=?,state='CREATED' WHERE username=? AND id=?",
        key,
        username,
        id);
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
    db.update(
        "UPDATE jira_recurring_proposals SET internal_recorded=?,links_recorded=? WHERE username=?"
            + " AND id=?",
        internal,
        linked,
        username,
        id);
    return list(username).stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow();
  }

  public void dismiss(String username, String id) {
    if (db.update(
            "UPDATE jira_recurring_proposals SET state='DISMISSED' WHERE username=? AND id=? AND"
                + " state IN ('NEW','REJECTED')",
            username,
            id)
        != 1) throw new IllegalArgumentException("این پیشنهاد قابل رد کردن نیست.");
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
    var union = new HashSet<>(a);
    union.addAll(b);
    var overlap = new HashSet<>(a);
    overlap.retainAll(b);
    return overlap.size() >= 3
        && !union.isEmpty()
        && (double) overlap.size() / union.size() >= threshold;
  }

  private String serialize(List<Source> refs) {
    try {
      return json.writeValueAsString(refs);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private List<Source> parse(String text) {
    try {
      return json.readValue(text, new TypeReference<List<Source>>() {});
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
