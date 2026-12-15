package ir.riton.radpa.application;

import ir.riton.radpa.ai.OpenAiPreparedClient.ReviewContext;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Deterministic retrieval hints and ranking, never proof of a shared cause. */
public final class JiraSimilarity {
  private static final Pattern WORD = Pattern.compile("(?<![\\p{L}\\p{N}_])[\\p{L}\\p{N}][\\p{L}\\p{N}_]{2,47}(?![\\p{L}\\p{N}_])");
  private static final Pattern CODE = Pattern.compile("\\b[A-Za-z][A-Za-z0-9_]{1,24}[-.][A-Za-z0-9_]+(?:[.-][A-Za-z0-9_]+)*\\b");
  private static final Set<String> STOP = Set.of("برای", "است", "این", "عدم", "خطا", "مشکل", "شده", "شود",
      "میشود", "لطفا", "سلام", "احترام", "درخواست", "بررسی", "مورد", "هنگام", "تیکت", "داریم", "دارد",
      "بعد", "قبل", "بود", "بوده", "کردن", "گردد", "امکان", "وجود", "می", "ticket", "error", "after", "before", "when", "while", "have", "been", "was", "are", "there",
      "the", "and", "with", "for", "from", "this", "that", "please", "hello", "regards", "issue", "request");

  private JiraSimilarity() {}

  public static String normalize(String text) {
    return Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKC)
        .toLowerCase(Locale.ROOT).replace('ي', 'ی').replace('ى', 'ی').replace('ك', 'ک')
        .replace('\u200c', ' ').replaceAll("[\\p{M}ـ]", "");
  }

  public static List<String> comments(List<String> comments) {
    return comments.stream().filter(Objects::nonNull)
        .filter(c -> !c.stripLeading().startsWith("[RADPA-")).toList();
  }

  private static Set<String> words(String text) {
    // Do not turn identities, credentials or per-request correlation IDs into search terms.
    String safe = text == null ? "" : text;
    safe = safe.replaceAll("(?i)(password|passwd|token|secret|api[_ -]?key|authorization|trace[_ -]?id|request[_ -]?id)\\s*[:=]\\s*\\S+", " ")
        .replaceAll("(?i)bearer\\s+\\S+", " ").replaceAll("(?i)\\b[A-Z0-9._%+-]{1,128}@[A-Z0-9.-]{1,128}", " ")
        .replaceAll("(?i)https?://\\S+|[a-f0-9]{8}-[a-f0-9-]{27,}|\\b[a-f0-9]{24,}\\b", " ");
    var result = new LinkedHashSet<String>();
    CODE.matcher(safe).results().map(m -> m.group().toLowerCase(Locale.ROOT))
        .filter(w -> w.length() <= 64).forEach(result::add);
    WORD.matcher(normalize(safe)).results().map(m -> m.group())
        .filter(w -> !STOP.contains(w) && !w.matches("\\p{N}+")).forEach(result::add);
    return result;
  }

  public static List<String> terms(ReviewContext source) {
    var weights = new LinkedHashMap<String, Double>();
    add(weights, source.title(), 5);
    add(weights, source.description(), 2);
    var relevant = comments(source.comments());
    // New replies often supply the operation/error absent from the initial report.
    for (int i = Math.max(0, relevant.size() - 6); i < relevant.size(); i++) add(weights, relevant.get(i), 3);
    return weights.entrySet().stream().sorted(Map.Entry.<String, Double>comparingByValue().reversed())
        .limit(12).map(Map.Entry::getKey).toList();
  }

  private static void add(Map<String, Double> weights, String text, double weight) {
    words(text).forEach(w -> weights.merge(w, weight + (w.matches("(?i).*(exception|timeout|deadlock|[_.-]).*") ? 2 : 0), Double::sum));
  }

  public static double score(List<String> terms, ReviewContext candidate) {
    var title = words(candidate.title());
    var description = words(candidate.description());
    var comments = words(String.join(" ", comments(candidate.comments())));
    double score = 0;
    for (int i = 0; i < terms.size(); i++) {
      String term = normalize(terms.get(i));
      double weight = 1.0 + (terms.size() - i) / (double)Math.max(1, terms.size());
      score += weight * (title.contains(term) ? 5 : description.contains(term) ? 2 : comments.contains(term) ? 1 : 0);
    }
    return score;
  }
}
