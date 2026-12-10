package ir.riton.radpa.integration.jira;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

/** Stable content identity without storing Jira source text. */
public final class JiraContent {
  private JiraContent() {}

  public static String bodyHash(String body) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(body.strip().getBytes(StandardCharsets.UTF_8)));
    } catch (Exception failure) { throw new IllegalStateException(failure); }
  }

  public static String fingerprint(JiraIntakeReader.IntakeIssue issue) {
    try {
      var parts = List.of(issue.id(), issue.summary().title(), issue.description(),
          issue.summary().priority(), issue.summary().product(),
          issue.replies().stream().sorted(Comparator.comparing(JiraIntakeReader.CustomerReply::id))
              .map(reply -> List.of(reply.id(), reply.body())).toList());
      var bytes = new ObjectMapper().writeValueAsString(parts).getBytes(StandardCharsets.UTF_8);
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (Exception failure) {
      throw new IllegalStateException("Cannot identify Jira content", failure);
    }
  }
}
