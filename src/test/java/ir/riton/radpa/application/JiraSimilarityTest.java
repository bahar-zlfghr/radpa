package ir.riton.radpa.application;

import static org.assertj.core.api.Assertions.assertThat;
import ir.riton.radpa.ai.OpenAiPreparedClient.ReviewContext;
import java.util.List;
import org.junit.jupiter.api.Test;

class JiraSimilarityTest {
  @Test
  void normalizesPersianAndSearchesNewRepliesWithoutRobotEchoOrIdentities() {
    var source = new ReviewContext("QA-1", "سلام خطا در ذخیره پيش‌نويس", "password=hiddenvalue user@example.test",
        List.of("[RADPA-REVIEW:v1:old] fabricateddiagnosis", "زمان تأیید فاکتور DeadlockException رخ می‌دهد"));
    var terms = JiraSimilarity.terms(source);
    assertThat(terms).contains("پیش", "نویس", "deadlockexception", "فاکتور")
        .doesNotContain("سلام", "خطا", "hiddenvalue", "example", "fabricateddiagnosis");
    assertThat(JiraSimilarity.normalize("كاربري يکسان")).isEqualTo("کاربری یکسان");
  }

  @Test
  void termsAreWeightedRatherThanTakingTheBeginningOfDescription() {
    var source = new ReviewContext("QA-1", "Invoice save timeout", "introductory background filler wording ".repeat(10),
        List.of("Invoice save fails with DeadlockException ORA-00001"));
    assertThat(JiraSimilarity.terms(source).subList(0, 3)).contains("invoice", "save");
    assertThat(JiraSimilarity.terms(source)).contains("deadlockexception", "ora-00001");
  }

  @Test
  void ranksSpecificOverlapAboveGenericOneAndUsesCommentEvidence() {
    var terms = List.of("invoice", "save", "timeout");
    var relevant = new ReviewContext("QA-2", "Invoice save timeout", "", List.of());
    var generic = new ReviewContext("QA-3", "Login timeout", "", List.of());
    var comments = new ReviewContext("QA-4", "Reported failure", "", List.of("Invoice save timeout"));
    assertThat(JiraSimilarity.score(terms, relevant)).isGreaterThan(JiraSimilarity.score(terms, generic));
    assertThat(JiraSimilarity.score(terms, comments)).isPositive();
  }
}
