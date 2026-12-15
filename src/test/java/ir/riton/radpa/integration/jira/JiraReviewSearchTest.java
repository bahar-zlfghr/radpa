package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.assertThat;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JiraReviewSearchTest {
  private final ObjectMapper json = new ObjectMapper();

  @ParameterizedTest
  @ValueSource(ints = {2,3})
  void followsVersionSpecificPagesRanksOlderRelevantAndDeduplicates(int version) {
    var queries = new ArrayList<String>();
    var search = new JiraReviewSearch(version, request -> {
      String query = request.get("jql").toString(); queries.add(query);
      boolean later = "next".equals(request.get("nextPageToken")) || Integer.valueOf(1).equals(request.get("startAt"));
      return json.valueToTree(Map.of("issues", List.of(Map.of("key", later ? "OLD-2" : "NEW-3",
          "fields", Map.of("summary", later ? "Invoice save timeout" : "Login timeout", "description", ""))),
          "total", 2, "isLast", later, "nextPageToken", later ? "" : "next"));
    });
    assertThat(search.find("MAIN-1", List.of("Closed"), List.of("invoice", "save", "timeout"), ""))
        .containsExactly("OLD-2", "NEW-3");
    assertThat(queries).hasSize(4);
    assertThat(queries.getFirst()).contains("summary ~", "description ~", " AND ", "status IN (\"Closed\")")
        .doesNotContain("text ~");
    assertThat(queries.getLast()).contains("text ~");
    assertThat(queries).allMatch(q -> !q.contains("project =") && q.contains("key != \"MAIN-1\""));
  }

  @Test
  void handlesPersianVariantsAndRejectsJqlOrLuceneSyntaxInTerms() {
    var queries = new ArrayList<String>();
    var search = new JiraReviewSearch(3, request -> {
      queries.add(request.get("jql").toString()); return json.valueToTree(Map.of("issues", List.of()));
    });
    search.find("MAIN-1", List.of("Closed"), List.of("کاربری", "invoice*", "x\" OR project = SECRET"), "");
    assertThat(queries).singleElement().asString().contains("کاربری", "كاربري").doesNotContain("SECRET", "invoice*");
  }

  @Test
  void retainsBroadOnlyCandidatesWhenStrictResultsWouldFillTheShortlist() {
    var search = new JiraReviewSearch(3, request -> {
      boolean broad = request.get("jql").toString().contains("text ~");
      var issues = new ArrayList<Map<String, Object>>();
      for (int i = 1; i <= 24; i++) issues.add(Map.of("key", (broad ? "COMMENT-" : "STRICT-")+i,
          "fields", Map.of("summary", broad ? "Reported failure" : "Invoice save timeout")));
      return json.valueToTree(Map.of("issues", issues, "isLast", true));
    });
    var result = search.find("MAIN-1", List.of("Closed"), List.of("invoice", "save", "timeout"), "");
    assertThat(result).hasSize(12);
    assertThat(result.stream().filter(k -> k.startsWith("COMMENT-"))).hasSize(4);
  }

  @Test
  void capsRepeatingCursorsAndSkipsEmptyTerms() {
    var queries = new ArrayList<Map<String, Object>>();
    var search = new JiraReviewSearch(3, request -> {
      queries.add(request);
      return json.valueToTree(Map.of("issues", List.of(Map.of("key", "QA-2")), "nextPageToken", "same"));
    });
    assertThat(search.find("MAIN-1", List.of("Closed"), List.of(), "")).isEmpty();
    assertThat(queries).isEmpty();
    assertThat(search.find("MAIN-1", List.of("Closed"), List.of("timeout"), "")).containsExactly("QA-2");
    assertThat(queries).hasSize(2);
  }
}
