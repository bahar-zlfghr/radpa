package ir.riton.radpa.integration.jira;

import com.fasterxml.jackson.databind.JsonNode;
import ir.riton.radpa.ai.OpenAiPreparedClient.ReviewContext;
import ir.riton.radpa.application.JiraSimilarity;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Bounded two-pass retrieval. Jira permissions still govern every result. */
final class JiraReviewSearch {
  private static final int PASS_LIMIT = 24;
  private final int version;
  private final Function<Map<String, Object>, JsonNode> search;

  JiraReviewSearch(int version, Function<Map<String, Object>, JsonNode> search) {
    this.version = version;
    this.search = search;
  }

  List<String> find(String key, List<String> statuses, List<String> rawTerms, String typeFilter) {
    var terms = rawTerms.stream().filter(Objects::nonNull).map(JiraSimilarity::normalize)
        .filter(t -> t.length() <= 64 && t.matches("[\\p{L}\\p{N}_][\\p{L}\\p{N}_.-]{1,62}[\\p{L}\\p{N}_]")).distinct().limit(12).toList();
    if (!JiraResponses.validKey(key) || statuses.isEmpty() || terms.isEmpty()) return List.of();
    String base = "key != " + literal(key) + " AND status IN ("
        + statuses.stream().map(JiraReviewSearch::literal).collect(Collectors.joining(", ")) + ")" + typeFilter;
    var rows = new LinkedHashMap<String, ReviewContext>();
    var pairs = new ArrayList<String>();
    for (int i = 0; i < Math.min(terms.size(), 6); i++)
      for (int j = i + 1; j < Math.min(terms.size(), 6); j++)
        pairs.add("(" + clause(terms.get(i), false) + " AND " + clause(terms.get(j), false) + ")");
    if (!pairs.isEmpty()) fetch(base + " AND (" + String.join(" OR ", pairs) + ") ORDER BY updated DESC, key ASC", key, rows);
    var strictKeys = Set.copyOf(rows.keySet());
    // Always retain a comment-only/one-distinctive-term fallback; retrieval is not confirmation.
    String broad = terms.stream().map(t -> clause(t, true)).collect(Collectors.joining(" OR "));
    fetch(base + " AND (" + broad + ") ORDER BY updated DESC, key ASC", key, rows);
    var ranked = rows.values().stream().sorted(Comparator
        .<ReviewContext>comparingDouble(c -> JiraSimilarity.score(terms, c)).reversed()
        .thenComparing(ReviewContext::key)).map(ReviewContext::key).toList();
    var selected = new LinkedHashSet<>(ranked.stream().limit(8).toList());
    // Reserve up to four slots for broad-only hits (including matches present only in comments).
    ranked.stream().filter(k -> !strictKeys.contains(k) && !selected.contains(k)).limit(4).forEach(selected::add);
    ranked.stream().filter(k -> !selected.contains(k)).limit(12 - selected.size()).forEach(selected::add);
    return List.copyOf(selected);
  }

  private void fetch(String jql, String source, Map<String, ReviewContext> rows) {
    String token = "";
    var seenTokens = new HashSet<String>();
    int offset = 0;
    // Some Jira installations enforce a smaller page size; follow up to four pages within the cap.
    for (int page = 0; page < 4 && offset < PASS_LIMIT; page++) {
      var request = new LinkedHashMap<String, Object>();
      request.put("jql", jql);
      request.put("fields", List.of("summary", "description"));
      request.put("maxResults", PASS_LIMIT - offset);
      if (version == 3 && !token.isEmpty()) request.put("nextPageToken", token);
      if (version == 2) request.put("startAt", offset);
      JsonNode response = search.apply(request);
      JsonNode issues = response.path("issues");
      if (!issues.isArray()) throw JiraResponses.upstreamFailure();
      if (issues.isEmpty()) break;
      for (var row : issues) {
        if (++offset > PASS_LIMIT) break;
        String key = row.path("key").asText();
        if (JiraResponses.validKey(key) && !source.equals(key))
          rows.putIfAbsent(key, new ReviewContext(key, row.path("fields").path("summary").asText(),
              JiraRichText.text(row.path("fields").path("description")), List.of()));
      }
      if (version == 3) {
        token = response.path("nextPageToken").asText();
        if (response.path("isLast").asBoolean(false) || token.isEmpty() || !seenTokens.add(token)) break;
      } else if (offset >= response.path("total").asInt(offset)) break;
    }
  }

  private static String clause(String term, boolean allText) {
    var variants = new LinkedHashSet<String>();
    variants.add(term);
    variants.add(term.replace('ی', 'ي').replace('ک', 'ك'));
    String value = variants.stream().flatMap(v -> (allText ? List.of("text") : List.of("summary", "description"))
        .stream().map(field -> field + " ~ " + literal("\"" + v + "\"")))
        .collect(Collectors.joining(" OR "));
    return "(" + value + ")";
  }

  private static String literal(String value) {
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }
}
