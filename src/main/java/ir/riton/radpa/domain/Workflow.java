package ir.riton.radpa.domain;

import static ir.riton.radpa.domain.Model.*;

import java.util.*;
import java.util.regex.Pattern;

/** Pure workflow: all automatic decisions are grounded in explicitly recorded knowledge. */
public class Workflow {
  private static final Set<String> STOP =
      Set.of(
          "در", "از", "به", "با", "برای", "که", "این", "آن", "است", "شود", "شده", "لطفا", "سلام",
          "احترام", "می", "را", "و", "یا", "مورد", "تیکت", "بررسی");
  private static final Pattern WORDS = Pattern.compile("[\\p{L}\\p{N}]+");

  public record Match(Knowledge record, double score) {}

  public static String normalize(String s) {
    return Objects.toString(s, "")
        .replace('ي', 'ی')
        .replace('ى', 'ی')
        .replace('ك', 'ک')
        .replace('‌', ' ')
        .replace('‍', ' ')
        .replaceAll("[ًٌٍَُِّْ]", "")
        .toLowerCase(Locale.ROOT);
  }

  public static Set<String> tokens(String s) {
    var result = new LinkedHashSet<String>();
    var m = WORDS.matcher(normalize(s));
    while (m.find()) {
      var word = m.group();
      if (word.length() > 1 && !STOP.contains(word)) result.add(word);
    }
    return result;
  }

  public List<Match> search(Ticket ticket, List<Knowledge> knowledge) {
    var text = ticket.analysisTitle() + " " + ticket.analysisDescription();
    var q = tokens(text);
    var normalized = normalize(text);
    return knowledge.stream()
        .filter(
            k ->
                ticket.module == null
                    || ticket.module.equals("نامشخص")
                    || k.module == null
                    || k.module.isBlank()
                    || k.module.equals(ticket.module))
        .filter(
            k ->
                k.matchTerms == null
                    || k.matchTerms.stream()
                        .allMatch(term -> normalized.contains(normalize(term).trim())))
        .map(
            k -> {
              var words = tokens(k.title + " " + k.problem);
              long overlap = q.stream().filter(words::contains).count();
              double score = (double) overlap / Math.max(3, Math.max(q.size(), words.size()));
              return overlap >= 2 && score >= .28 ? new Match(k, score) : null;
            })
        .filter(Objects::nonNull)
        .sorted(Comparator.comparingDouble(Match::score).reversed().thenComparing(m -> m.record.id))
        .toList();
  }

  private boolean actionableMatch(Ticket ticket, Match m) {
    var k = m.record;
    if (!k.verified || k.sourceQuote == null || k.sourceQuote.isBlank()) return false;
    if (k.matchTerms != null && !k.matchTerms.isEmpty()) return true;
    var title = tokens(k.title);
    var query = tokens(ticket.analysisTitle() + " " + ticket.analysisDescription());
    return !title.isEmpty()
        && ((double) title.stream().filter(query::contains).count() / title.size()) >= .65;
  }

  public void analyze(Ticket t, List<Knowledge> knowledge, int waitMinutes, long at) {
    if (t.phase.equals("resolved")) return;
    review(t, knowledge, waitMinutes, at);
  }

  public void review(Ticket t, List<Knowledge> knowledge, int waitMinutes, long at) {
    boolean preserveWorkflow = t.humanStarted || t.phase.equals("resolved");
    if (!preserveWorkflow) ExplicitFields.extract(t);
    var ranked = search(t, knowledge);
    // Raw retrieval and actionable knowledge have separate budgets.
    var selected = new LinkedHashMap<String, Match>();
    ranked.stream()
        .filter(m -> actionableMatch(t, m))
        .limit(3)
        .forEach(m -> selected.put(m.record.id, m));
    ranked.stream()
        .filter(m -> !m.record.verified)
        .limit(2)
        .forEach(m -> selected.put(m.record.id, m));
    var found = new ArrayList<>(selected.values());
    var grounded = found.stream().filter(m -> actionableMatch(t, m)).limit(1).toList();
    // Use one coherent experience instead of unioning unrelated checklists.
    if (!grounded.isEmpty()) {
      var first = grounded.getFirst();
      boolean conflict =
          ranked.stream()
              .filter(
                  m ->
                      actionableMatch(t, m)
                          && !m.record.id.equals(first.record.id)
                          && m.score >= first.score - .05)
              .anyMatch(
                  m ->
                      !new HashSet<>(m.record.requirements)
                          .equals(new HashSet<>(first.record.requirements)));
      if (conflict) grounded = List.of();
    }
    final var actionable = grounded;
    var evidence =
        found.stream()
            .map(
                m -> {
                  var k = m.record;
                  return new Evidence(
                      k.id,
                      k.title,
                      k.source,
                      k.sourceQuote == null || k.sourceQuote.isBlank() ? k.problem : k.sourceQuote,
                      actionable.stream().anyMatch(g -> g.record.id.equals(k.id)) ? k.solution : "",
                      k.verified,
                      m.score);
                })
            .toList();
    var needed = new LinkedHashSet<String>();
    grounded.forEach(m -> needed.addAll(m.record.requirements));
    needed.retainAll(FIELD_LABELS.keySet());
    var missing = needed.stream().filter(k -> t.fields.getOrDefault(k, "").isBlank()).toList();
    var recommendation =
        grounded.stream().anyMatch(m -> "technical".equals(m.record.route))
            ? "پیشنهاد بررسی پشتیبانی فنی"
            : "پیشنهاد بررسی توسط پشتیبان";
    if (preserveWorkflow) {
      t.suggestions =
          new ArrayList<>(
              List.of(
                  new Suggestion(
                      grounded.isEmpty()
                          ? "سابقه قابل اتکایی برای راهنمایی پیدا نشد؛ تصمیم با کارشناس است."
                          : recommendation,
                      evidence,
                      at)));
      return;
    }
    t.evidence = new ArrayList<>(evidence);
    t.missing = new ArrayList<>(missing);
    t.routeSuggestion =
        grounded.isEmpty() ? "رسیدگی توسط پشتیبان بدون راهنمای حدسی" : recommendation;
    if (t.urgent) {
      t.phase = "support";
      t.queue = "support";
      t.deadline = null;
      t.audit(
          "تیکت فوری برای رسیدگی انسانی در دسترس است؛ تکمیل اطلاعات مانع رسیدگی نیست.",
          at,
          "internal");
      return;
    }
    if (grounded.isEmpty()) {
      t.phase = "support";
      t.queue = "support";
      t.deadline = null;
      t.missing.clear();
      t.audit(
          "سابقه معتبر کافی پیدا نشد؛ تیکت بدون پرسش یا راهکار حدسی به پشتیبان سپرده شد.",
          at,
          "internal");
      return;
    }
    if (!missing.isEmpty() && t.followupClosed) {
      t.phase = "support";
      t.queue = "support";
      t.deadline = null;
      return;
    }
    if (!missing.isEmpty()) {
      var fresh = missing.stream().filter(k -> !t.requested.contains(k)).toList();
      if (!fresh.isEmpty()) {
        var names = String.join("، ", fresh.stream().map(FIELD_LABELS::get).toList());
        t.comments.add(
            new Comment(
                Model.id(),
                "ردپا",
                "bot",
                "برای بررسی درخواست، لطفاً " + names + " را اعلام فرمایید.",
                at,
                grounded.stream().map(m -> m.record.id).toList()));
        t.requested.addAll(fresh);
        t.audit("درخواست اطلاعات بر اساس سابقه مستند ثبت شد.", at, "comment");
      }
      if (!t.phase.equals("waiting")) {
        t.waitingSince = t.isJira() ? null : at;
        t.deadline = t.isJira() ? null : Math.addExact(at, waitMinutes * 60000L);
        t.phase = "waiting";
        t.queue = "awaiting";
        t.audit("انتقال خودکار به انتظار تکمیل اطلاعات.", at, "transition");
      }
    } else {
      t.phase = "ready";
      t.deadline = null;
      t.audit(
          "پرونده آماده شد؛ تحویل یا ارجاع بعدی با تصمیم کارشناس انجام می‌شود.", at, "internal");
    }
  }

  public boolean expire(Ticket t, long at) {
    if (!t.phase.equals("waiting") || t.humanStarted || t.deadline == null || at < t.deadline)
      return false;
    t.followupClosed = true;
    t.phase = "support";
    t.queue = "support";
    t.deadline = null;
    t.audit(
        "مهلت انتظار پایان یافت؛ تیکت با نواقص باقی‌مانده خودکار به صف پشتیبان تحویل شد.",
        at,
        "transition");
    return true;
  }

  public void start(Ticket t, long at) {
    requireOpen(t);
    if (t.humanStarted) return;
    t.humanStarted = true;
    t.phase = "handling";
    t.queue = "support";
    t.deadline = null;
    t.audit("کارشناس رسیدگی را آغاز کرد؛ تغییرات خودکار تیکت متوقف شد.", at, "human");
  }

  public void handover(Ticket t, long at) {
    requireOpen(t);
    if (t.humanStarted)
      throw new IllegalArgumentException("کنترل پرونده با کارشناس رسیدگی‌کننده است.");
    t.followupClosed = true;
    t.phase = "support";
    t.queue = "support";
    t.deadline = null;
    t.audit("پرونده با اقدام کارشناس به صف پشتیبان تحویل شد.", at, "human");
  }

  public void reply(Ticket t, String text, Map<String, String> values, long at) {
    requireOpen(t);
    var fields = new LinkedHashMap<String, String>();
    if (values != null)
      values.forEach(
          (k, v) -> {
            if (!FIELD_LABELS.containsKey(k))
              throw new IllegalArgumentException("نوع اطلاعات شناخته نشد.");
            if (v != null && !v.isBlank()) {
              if (v.length() > 6000)
                throw new IllegalArgumentException("اطلاعات واردشده بیش از حد طولانی است.");
              fields.put(k, v.trim());
            }
          });
    if ((text == null || text.isBlank()) && fields.isEmpty())
      throw new IllegalArgumentException("پاسخ یا اطلاعات تکمیلی را وارد کنید.");
    t.comments.add(
        new Comment(
            Model.id(),
            "درخواست‌کننده",
            "user",
            text == null || text.isBlank() ? "اطلاعات تکمیلی در فرم ثبت شد." : text.trim(),
            at,
            List.of()));
    t.fields.putAll(fields);
    if (!t.humanStarted && !t.followupClosed && "waiting".equals(t.phase)) {
      t.waitingSince = at;
      t.deadline = null;
      t.phase = "new";
      t.requested.clear();
    }
  }

  public Knowledge resolve(
      Ticket t, String cause, String solution, List<String> requirements, String route, long at) {
    requireOpen(t);
    if (!t.humanStarted) throw new IllegalArgumentException("ابتدا رسیدگی را آغاز کنید.");
    if (cause == null || cause.isBlank() || solution == null || solution.isBlank())
      throw new IllegalArgumentException("علت و اقدام انجام‌شده را ثبت کنید.");
    if (!Set.of("support", "technical").contains(route))
      throw new IllegalArgumentException("مسیر نامعتبر است.");
    if (requirements.stream().anyMatch(k -> !FIELD_LABELS.containsKey(k)))
      throw new IllegalArgumentException("نوع اطلاعات شناخته نشد.");
    var k = new Knowledge();
    k.id = Model.id();
    k.title = t.isJira() ? "نتیجه رسیدگی " + t.key : t.title;
    k.problem = t.isJira() ? cause.trim() : t.description;
    k.module = t.module;
    k.cause = cause.trim();
    k.solution = solution.trim();
    k.requirements = new ArrayList<>(new LinkedHashSet<>(requirements));
    k.route = route;
    k.verified = true;
    k.reviewer = "ثبت نتیجه رسیدگی انسانی";
    k.reviewedAt = at;
    k.applicability = "نتیجه ثبت‌شده همین نوع درخواست؛ شرایط جدید باید توسط کارشناس بررسی شود.";
    k.source = t.key + " · نتیجه ثبت‌شده کارشناس";
    k.sourceQuote = "نتیجه ثبت‌شده کارشناس: " + k.cause + "؛ اقدام: " + k.solution;
    k.createdAt = at;
    t.phase = "resolved";
    t.deadline = null;
    t.audit("نتیجه کارشناس ثبت و به دانش قابل بازیابی افزوده شد.", at, "human");
    return k;
  }

  private void requireOpen(Ticket t) {
    if (t.phase.equals("resolved"))
      throw new IllegalArgumentException("این تیکت تعیین تکلیف شده است.");
  }
}
