package ir.riton.radpa.domain;

import java.util.List;
import java.util.Map;

/** Closure-review data shared by the use case, persistence and HTTP boundaries. */
public final class JiraClosureReview {
  private JiraClosureReview() {}

  public record Item(String id, String label, boolean required) {}

  public record Template(long version, List<Item> items) {}

  public record Answers(
      Map<String, Boolean> checks, String problemSummary, String cause, String solution) {}

  public record Review(
      String id,
      String issueId,
      String issueKey,
      int cycle,
      String owner,
      long version,
      long templateVersion,
      List<Item> items,
      Answers answers,
      ClosureReviewState state) {}
}
