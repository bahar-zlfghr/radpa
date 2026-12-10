package ir.riton.radpa.application;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraReview;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.ai.OpenAiPreparedClient;
import ir.riton.radpa.ai.OpenAiPreparedClient.ReviewContext;
import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public final class JiraTicketReview {
  private static final String MARKER = "[RADPA-REVIEW:v1:";
  private static final int MAX_CONTEXT_CHARS = 100_000;
  private static final Pattern TERM = Pattern.compile("[\\p{L}\\p{N}]{3,48}");
  private static final Set<String> COMMON_TERMS =
      Set.of("برای", "است", "این", "عدم", "خطا", "مشکل", "شده", "میشود", "ticket", "error", "the", "and", "with");
  private final Object[] locks = IntStream.range(0, 64).mapToObj(index -> new Object()).toArray();
  private final OpenAiPreparedClient ai;
  private final ObjectMapper json;
  private final List<String> statuses;

  public JiraTicketReview(OpenAiPreparedClient ai, ObjectMapper json,
      @Value("${radpa.jira.review.statuses:تحویل به مشتری,بسته شده}") String statuses) {
    this.ai = ai;
    this.json = json;
    this.statuses = Arrays.stream(statuses.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
  }

  public boolean configured() {
    return ai.jiraTriageConfigured() && !statuses.isEmpty();
  }

  public Analysis analyze(AtlassianJiraReader jira, RadpaService.JiraReference expected) {
    var current = jira.reviewIssue(expected.key());
    if (!expected.issueId().equals(current.issue().id()))
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, jiraReview("sourceMismatch"));
    var input = context(current, current.comments().stream().filter(c -> !c.startsWith(MARKER)).toList());
    var terms = TERM.matcher(input.title() + " " + input.description()).results()
        .map(match -> match.group().toLowerCase(Locale.ROOT)).filter(term -> !COMMON_TERMS.contains(term))
        .distinct().limit(8).toList();
    var candidates = new ArrayList<ReviewContext>();
    var links = new LinkedHashMap<String, URI>();
    for (String key : jira.reviewCandidates(expected.key(), statuses, terms)) {
      try {
        var candidate = jira.reviewIssue(key);
        if (statuses.stream().noneMatch(status -> status.equals(candidate.issue().statusId())
            || status.equalsIgnoreCase(candidate.issue().summary().status()))) continue;
        candidates.add(context(candidate, candidate.comments()));
        links.put(key, candidate.issue().browseUrl());
      } catch (ResponseStatusException e) {
        if (e.getStatusCode() != HttpStatus.NOT_FOUND) throw e;
      }
    }
    var serialized = json.valueToTree(new ReviewInputs(input, candidates)).toString();
    if (serialized.length() > MAX_CONTEXT_CHARS)
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, jiraReview("tooLarge"));
    var output = ai.reviewJiraTicket(input, candidates);
    if (output == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, jiraReview("modelFailed"));
    var matches = output.similar().stream().filter(item -> links.containsKey(item.key()))
        .map(item -> new Match(item.key(), links.get(item.key()), item.reason(), item.resolution())).toList();
    return new Analysis(current.issue(), output.summary(), output.followUp(), matches, digest(serialized));
  }

  public boolean publish(AtlassianJiraReader jira, Analysis analysis) {
    var issue = analysis.source();
    if (!"service_desk".equals(issue.projectType())) return false;
    String key = issue.summary().key();
    String overview = jiraReview("overviewNote") + "\n" + analysis.summary()
        + (analysis.followUp().isBlank() ? "" : "\n\n" + jiraReview("followUp") + "\n" + analysis.followUp());
    String matches = analysis.similar().isEmpty() ? jiraReview("empty") : analysis.similar().stream()
        .map(m -> m.key() + " — " + m.url() + "\n" + m.reason()
            + (m.resolution().isBlank() ? "" : "\n" + m.resolution()))
        .collect(Collectors.joining("\n\n"));
    synchronized (locks[Math.floorMod(key.hashCode(), locks.length)]) {
      try {
        jira.publishReviewNote(key, MARKER + analysis.revision() + ":overview]", overview);
        jira.publishReviewNote(key, MARKER + analysis.revision() + ":similar]", jiraReview("searchNote") + "\n" + matches);
        return true;
      } catch (ResponseStatusException failure) {
        return false;
      }
    }
  }

  public String publicFollowUp(IntakeIssue issue) {
    var context = new ReviewContext(issue.summary().key(), issue.summary().title(),
        issue.description(), issue.replies().stream().map(reply -> reply.body()).toList());
    if (json.valueToTree(context).toString().length() > MAX_CONTEXT_CHARS) return "";
    var result = ai.reviewJiraTicket(context, List.of());
    return result == null ? "" : result.followUp();
  }

  private static ReviewContext context(AtlassianJiraReader.ReviewIssue source, List<String> comments) {
    return new ReviewContext(source.issue().summary().key(), source.issue().summary().title(),
        source.issue().description(), comments);
  }

  private static String digest(String value) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  public record Match(String key, URI url, String reason, String resolution) {}
  public record Analysis(IntakeIssue source, String summary, String followUp, List<Match> similar, String revision) {}
  private record ReviewInputs(ReviewContext ticket, List<ReviewContext> candidates) {}
}
