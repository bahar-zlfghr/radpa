package ir.riton.radpa.application;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraReview;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.ai.OpenAiPreparedClient;
import ir.riton.radpa.ai.OpenAiPreparedClient.ReviewContext;
import ir.riton.radpa.application.port.JiraReviewGateway;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.List;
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
  private final Object[] locks = IntStream.range(0, 64).mapToObj(index -> new Object()).toArray();
  private final OpenAiPreparedClient ai;
  private final ObjectMapper json;
  private final List<String> statuses;
  @org.springframework.beans.factory.annotation.Autowired private JiraIssueLinks issueLinks;

  public JiraTicketReview(OpenAiPreparedClient ai, ObjectMapper json,
      @Value("${radpa.jira.review.statuses:تحویل به مشتری,بسته شده}") String statuses) {
    this.ai = ai;
    this.json = json;
    this.statuses = Arrays.stream(statuses.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
  }

  public boolean configured() {
    return ai.jiraTriageConfigured() && !statuses.isEmpty();
  }

  public Analysis analyze(JiraReviewGateway jira, RadpaService.JiraReference expected) {
    var current = jira.reviewIssue(expected.key());
    if (!expected.issueId().equals(current.issue().id()))
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, jiraReview("sourceMismatch"));
    return analyze(jira, current, completedFeature(current.issue()));
  }

  public Analysis analyzeCompletedFeature(JiraReviewGateway jira, String key) {
    var current = jira.reviewIssue(key);
    if (!completedFeature(current.issue()))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, jiraReview("featureRequired"));
    return analyze(jira, current, true);
  }

  private Analysis analyze(JiraReviewGateway jira, ir.riton.radpa.application.port.JiraEvidenceGateway.ReviewIssue current, boolean feature) {
    var input = context(current, JiraSimilarity.comments(current.comments()));
    if (json.valueToTree(new ReviewInputs("similarity-v4", input, List.of())).toString().length() > MAX_CONTEXT_CHARS)
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, jiraReview("tooLarge"));
    var terms = JiraSimilarity.terms(input);
    var candidates = new ArrayList<ReviewContext>();
    var links = new LinkedHashMap<String, IntakeIssue>();
    var candidateKeys = feature ? jira.supportReviewCandidates(input.key(), statuses, terms)
        : java.util.stream.Stream.concat(jira.supportReviewCandidates(input.key(), statuses, terms).stream(),
            jira.developmentReviewCandidates(input.key(), statuses, terms).stream()).distinct().toList();
    for (String key : candidateKeys) {
      try {
        var candidate = jira.reviewIssue(key);
        if (feature && !"Support".equalsIgnoreCase(candidate.issue().summary().type())) continue;
        if (statuses.stream().noneMatch(status -> status.equals(candidate.issue().statusId())
            || status.equalsIgnoreCase(candidate.issue().summary().status()))) continue;
        candidates.add(context(candidate, JiraSimilarity.comments(candidate.comments())));
        links.put(key, candidate.issue());
      } catch (ResponseStatusException e) {
        if (e.getStatusCode() != HttpStatus.NOT_FOUND) throw e;
      }
    }
    candidates.sort(java.util.Comparator.<ReviewContext>comparingDouble(c -> JiraSimilarity.score(terms, c))
        .reversed().thenComparing(ReviewContext::key));
    var selected = candidates.stream().limit(12).toList();
    var serialized = json.valueToTree(new ReviewInputs("similarity-v4", input, selected)).toString();
    if (serialized.length() > MAX_CONTEXT_CHARS)
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, jiraReview("tooLarge"));
    var output = ai.reviewJiraTicket(input, selected);
    if (output == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, jiraReview("modelFailed"));
    var matches = output.similar().stream().filter(Objects::nonNull)
        .filter(item -> item.decision() == OpenAiPreparedClient.SimilarityDecision.SIMILAR).map(item -> {
      var source = links.get(item.key());
      var candidate = selected.stream().filter(c -> c.key().equals(item.key())).findFirst().orElse(null);
      String text = candidate == null ? "" : candidate.title()+"\n"+candidate.description()+"\n"+String.join("\n",candidate.comments());
      if (source == null || source.browseUrl() == null || candidate == null
          || item.reason() == null || item.reason().isBlank() || item.reason().length() > 1200) return null;
      String resolution = verifiedExcerpt(text, item.resolution());
      String sourceQuote = verifiedExcerpt(text, item.sourceQuote());
      return new Match(item.key(), source.browseUrl(), source.summary().title(), source.summary().status(),
          item.reason(), resolution, sourceQuote);
    }).filter(Objects::nonNull).collect(Collectors.toMap(Match::key, m -> m, (a,b) -> a, LinkedHashMap::new))
        .values().stream().limit(3).toList();
    return new Analysis(current.issue(), output.summary(), feature ? "" : output.followUp(), matches,
        digest(serialized), feature);
  }

  private static String verifiedExcerpt(String text, String quote) {
    return quote != null && !quote.isBlank() && quote.length() <= 1500
        && !quote.contains("[REDACTED") && text.contains(quote) ? quote : "";
  }

  private static boolean completedFeature(IntakeIssue issue) {
    return issue.closed() && "Feature".equalsIgnoreCase(issue.summary().type());
  }

  public boolean publish(JiraReviewGateway jira, Analysis analysis) {
    return publish(jira,analysis,"radpa-review");
  }

  public boolean publish(JiraReviewGateway jira, Analysis analysis, String actor) {
    var issue = analysis.source();
    if (analysis.supportLinks() || !"service_desk".equals(issue.projectType())) return false;
    String key = issue.summary().key();
    String overview = jiraReview("overviewNote") + "\n" + analysis.summary()
        + (analysis.followUp().isBlank() ? "" : "\n\n" + jiraReview("followUp") + "\n" + analysis.followUp());
    String matches = analysis.similar().isEmpty() ? jiraReview("empty") : analysis.similar().stream()
        .map(m -> m.key() + " — " + m.url() + "\n" + m.reason()
            + (m.sourceQuote().isBlank() ? "" : "\nشاهد ثبت‌شده: " + m.sourceQuote())
            + (m.resolution().isBlank() ? "" : "\nاقدام ثبت‌شده در سابقه: " + m.resolution()))
        .collect(Collectors.joining("\n\n"));
    synchronized (locks[Math.floorMod(key.hashCode(), locks.length)]) {
      try {
        if (!ir.riton.radpa.integration.jira.JiraContent.fingerprint(issue).equals(
            ir.riton.radpa.integration.jira.JiraContent.fingerprint(jira.reviewIssue(key).issue()))) return false;
        boolean linked=true;
        if (issueLinks != null) for (var match:analysis.similar())
          linked &= issueLinks.ensure(jira,key,issue.id(),match.key(),actor);
        jira.publishReviewNote(key, MARKER + analysis.revision() + ":overview]", overview);
        jira.publishReviewNote(key, MARKER + analysis.revision() + ":similar]", jiraReview("searchNote") + "\n" + matches);
        return linked;
      } catch (ResponseStatusException failure) {
        return false;
      }
    }
  }

  private static ReviewContext context(ir.riton.radpa.application.port.JiraEvidenceGateway.ReviewIssue source, List<String> comments) {
    return new ReviewContext(source.issue().summary().key(), source.issue().summary().title(),
        source.issue().description(), comments, source.issue().summary().product(),
        source.issue().summary().type(), source.issue().summary().status());
  }

  private static String digest(String value) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  public record Match(String key, URI url, String title, String status, String reason, String resolution, String sourceQuote) {
    public Match(String key,URI url,String title,String status,String reason,String resolution) {
      this(key,url,title,status,reason,resolution,"");
    }
  }
  public record Analysis(IntakeIssue source, String summary, String followUp, List<Match> similar, String revision,
                         boolean supportLinks, Readiness readiness) {
    public Analysis(IntakeIssue source, String summary, String followUp, List<Match> similar, String revision, boolean supportLinks) {
      this(source, summary, followUp, similar, revision, supportLinks, Readiness.INSUFFICIENT_EVIDENCE);
    }
    public Analysis(IntakeIssue source, String summary, String followUp, List<Match> similar, String revision) {
      this(source, summary, followUp, similar, revision, false);
    }
  }
  public enum Readiness { COMPLETE, INCOMPLETE, INSUFFICIENT_EVIDENCE }
  private record ReviewInputs(String algorithm, ReviewContext ticket, List<ReviewContext> candidates) {}
}
