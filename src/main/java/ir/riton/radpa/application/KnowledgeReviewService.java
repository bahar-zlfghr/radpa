package ir.riton.radpa.application;

import ir.riton.radpa.domain.*;
import ir.riton.radpa.persistence.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class KnowledgeReviewService {
  private final KnowledgeRepository knowledge;
  private final ImportGuardRepository guard;

  public KnowledgeReviewService(KnowledgeRepository k, ImportGuardRepository g) {
    knowledge = k;
    guard = g;
  }

  public record Review(
      long version,
      String title,
      String problem,
      String module,
      String reviewer,
      String applicability,
      List<String> matchTerms,
      List<String> requirements,
      Map<String, String> fieldEvidence,
      String sourceQuote,
      String solution,
      String route) {}

  @Transactional
  public Knowledge approve(String sourceId, Review r) {
    if (r == null) throw new IllegalArgumentException("بازبینی خالی است.");
    guard.lockImport().orElseThrow();
    var source =
        knowledge
            .findById(sourceId)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "سابقه پیدا نشد."));
    if (source.version != r.version)
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "سابقه تغییر کرده است؛ دوباره آن را بخوانید.");
    if (source.originId != null)
      throw new IllegalArgumentException("بازبینی را از سابقه اصلی آغاز کنید.");
    require(r.title, 180, "عنوان");
    require(r.problem, 4000, "شرح الگو");
    require(r.module, 100, "حوزه");
    require(r.reviewer, 200, "نام بازبین");
    require(r.applicability, 2000, "شرایط کاربرد");
    require(r.sourceQuote, 6000, "شاهد منبع");
    var text =
        Objects.toString(source.problem, "") + "\n" + Objects.toString(source.sourceQuote, "");
    if (!text.contains(r.sourceQuote.trim()))
      throw new IllegalArgumentException(
          "شاهد باید عیناً در متن سابقه انتخاب‌شده وجود داشته باشد.");
    if (r.matchTerms == null || r.matchTerms.isEmpty() || r.matchTerms.size() > 8)
      throw new IllegalArgumentException("حداقل یک عبارت لازم برای محدوده کاربرد مشخص کنید.");
    var terms = new ArrayList<String>();
    for (var term : r.matchTerms) {
      require(term, 100, "عبارت کاربرد");
      terms.add(term.trim());
    }
    if (r.requirements == null || r.requirements.size() > 7)
      throw new IllegalArgumentException("اطلاعات ضروری نامعتبر است.");
    var required = new LinkedHashSet<>(r.requirements);
    var quotes = new LinkedHashMap<String, String>();
    for (var field : required) {
      if (!Model.FIELD_LABELS.containsKey(field))
        throw new IllegalArgumentException("نوع اطلاعات شناخته نشد.");
      var quote = r.fieldEvidence == null ? null : r.fieldEvidence.get(field);
      require(quote, 2000, "شاهد هر اطلاعات ضروری");
      if (!text.contains(quote.trim()))
        throw new IllegalArgumentException(
            "شاهد اطلاعات ضروری باید عیناً در سابقه وجود داشته باشد.");
      quotes.put(field, quote.trim());
    }
    if (r.route == null || !Set.of("support", "technical").contains(r.route))
      throw new IllegalArgumentException("مسیر نامعتبر است.");
    if (r.solution != null && !r.solution.isBlank() && !text.contains(r.solution.trim()))
      throw new IllegalArgumentException(
          "در این نسخه، راهکار باید نقل مستقیم از نتیجه ثبت‌شده باشد؛ در نبود آن خالی بگذارید.");
    var k = new Knowledge();
    k.id = Model.id();
    k.originId = source.id;
    k.synthetic = source.synthetic;
    k.title = r.title.trim();
    k.problem = r.problem.trim();
    k.module = r.module.trim();
    k.reviewer = r.reviewer.trim();
    k.reviewedAt = System.currentTimeMillis();
    k.createdAt = k.reviewedAt;
    k.applicability = r.applicability.trim();
    k.matchTerms = terms;
    k.requirements = new ArrayList<>(required);
    k.fieldEvidence = quotes;
    k.source = source.source;
    k.sourceQuote = r.sourceQuote.trim();
    k.solution = Objects.toString(r.solution, "").trim();
    k.route = r.route;
    k.verified = true;
    return knowledge.saveAndFlush(k);
  }

  @Transactional
  public void revoke(String id, long version) {
    guard.lockImport().orElseThrow();
    var k =
        knowledge
            .findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "دانش پیدا نشد."));
    if (k.version != version)
      throw new ResponseStatusException(HttpStatus.CONFLICT, "دانش تغییر کرده است.");
    k.verified = false;
    knowledge.flush();
  }

  private void require(String value, int max, String label) {
    if (value == null || value.isBlank() || value.length() > max)
      throw new IllegalArgumentException(label + " را با طول معتبر وارد کنید.");
  }
}
