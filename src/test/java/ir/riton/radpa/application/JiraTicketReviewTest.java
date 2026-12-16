package ir.riton.radpa.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.ai.OpenAiPreparedClient;
import ir.riton.radpa.ai.OpenAiPreparedClient.RelatedIssue;
import ir.riton.radpa.ai.OpenAiPreparedClient.SimilarityDecision;
import ir.riton.radpa.ai.OpenAiPreparedClient.TicketReview;
import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import ir.riton.radpa.application.port.JiraEvidenceGateway.ReviewIssue;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.integration.jira.JiraReader.Summary;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class JiraTicketReviewTest {
  @Test
  void checksCandidateStatusAgainAndUsesOnlyReadCandidatesInTheOutput() {
    var ai = mock(OpenAiPreparedClient.class);
    var jira = mock(AtlassianJiraReader.class);
    var review = new JiraTicketReview(ai, new ObjectMapper(), "Closed,Customer Delivery");
    when(jira.reviewIssue("MAIN-1")).thenReturn(issue("MAIN-1", "101", "Open", "Remaining public reply"));
    when(jira.supportReviewCandidates(eq("MAIN-1"), eq(List.of("Closed", "Customer Delivery")), anyList()))
        .thenReturn(List.of("OTHER-2", "OTHER-3"));
    when(jira.reviewIssue("OTHER-2")).thenReturn(issue("OTHER-2", "102", "Closed", "Internal resolution"));
    when(jira.reviewIssue("OTHER-3")).thenReturn(issue("OTHER-3", "103", "Reopened", "Ineligible content"));
    when(ai.reviewJiraTicket(any(), anyList())).thenAnswer(call -> {
      List<OpenAiPreparedClient.ReviewContext> candidates = call.getArgument(1);
      assertThat(candidates).singleElement().satisfies(candidate -> {
        assertThat(candidate.key()).isEqualTo("OTHER-2");
        assertThat(candidate.comments()).containsExactly("Internal resolution");
      });
      return new TicketReview("Summary", "", List.of(new RelatedIssue("OTHER-2", "Same timeout", "Invented fix", "Internal resolution", "Gateway cannot open request", SimilarityDecision.SIMILAR),
          new RelatedIssue("OTHER-3", "Should not appear", "")));
    });

    var reference = new RadpaService.JiraReference("MAIN-1", "101");
    var result = review.analyze(jira, reference);
    when(jira.reviewIssue("MAIN-1")).thenReturn(issue("MAIN-1", "101", "Open", "Remaining public reply",
        "[RADPA-REVIEW:v1:" + result.revision() + ":overview]\nEarlier result"));
    assertThat(review.analyze(jira, reference).revision()).isEqualTo(result.revision());
    assertThat(result.similar()).extracting(JiraTicketReview.Match::key).containsExactly("OTHER-2");
    assertThat(result.similar().getFirst().resolution()).isEmpty();
    assertThat(result.similar().getFirst().sourceQuote()).isEqualTo("Internal resolution");
    assertThat(review.publish(jira, result)).isTrue();
    verify(jira).publishReviewNote(eq("MAIN-1"), endsWith(":overview]"), contains("Summary"));
    verify(jira).publishReviewNote(eq("MAIN-1"), endsWith(":similar]"), contains("OTHER-2"));
  }

  @Test
  void aCompletedFeatureFindsOnlyEligibleSupportLinksAndPublishesNothing() {
    var ai = mock(OpenAiPreparedClient.class);
    var jira = mock(AtlassianJiraReader.class);
    var review = new JiraTicketReview(ai, new ObjectMapper(), "Closed,Customer Delivery");
    when(jira.reviewIssue("DEV-1")).thenReturn(typedIssue("DEV-1", "Feature", "Done", true));
    when(jira.supportReviewCandidates(eq("DEV-1"), eq(List.of("Closed", "Customer Delivery")), anyList()))
        .thenReturn(List.of("SUP-2", "DEV-3", "SUP-4"));
    when(jira.reviewIssue("SUP-2")).thenReturn(typedIssue("SUP-2", "Support", "Closed", true));
    when(jira.reviewIssue("DEV-3")).thenReturn(typedIssue("DEV-3", "Feature", "Closed", true));
    when(jira.reviewIssue("SUP-4")).thenReturn(typedIssue("SUP-4", "Support", "Open", false));
    when(ai.reviewJiraTicket(any(), anyList())).thenAnswer(call -> {
      List<OpenAiPreparedClient.ReviewContext> candidates = call.getArgument(1);
      assertThat(candidates).extracting(OpenAiPreparedClient.ReviewContext::key).containsExactly("SUP-2");
      return new TicketReview("Feature review", "An unrelated follow-up", List.of(
          new RelatedIssue("SUP-2", "Same failure", "", "Observed after approval", "Saving an approved invoice fails", SimilarityDecision.SIMILAR), new RelatedIssue("DEV-3", "Wrong type", "")));
    });

    var result = review.analyzeCompletedFeature(jira, "DEV-1");
    assertThat(result.supportLinks()).isTrue();
    assertThat(result.followUp()).isEmpty();
    assertThat(result.similar()).singleElement().satisfies(link -> {
      assertThat(link.key()).isEqualTo("SUP-2");
      assertThat(link.title()).isEqualTo("Invoice save timeout");
      assertThat(link.status()).isEqualTo("Closed");
      assertThat(link.url()).isEqualTo(URI.create("https://jira.example.test/browse/SUP-2"));
    });
    assertThat(review.publish(jira, result)).isFalse();
    verify(jira, never()).publishReviewNote(anyString(), anyString(), anyString());

    when(jira.reviewIssue("DEV-1")).thenReturn(typedIssue("DEV-1", "Feature", "In Progress", false));
    assertThatThrownBy(() -> review.analyzeCompletedFeature(jira, "DEV-1"))
        .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode().value()).isEqualTo(400));
    verify(jira, times(1)).supportReviewCandidates(eq("DEV-1"), anyList(), anyList());
  }

  @Test
  void ordinaryReviewSearchesNewRepliesWithoutRequiringAnExactCurrentQuote() {
    var ai = mock(OpenAiPreparedClient.class);
    var jira = mock(AtlassianJiraReader.class);
    var review = new JiraTicketReview(ai, new ObjectMapper(), "Closed");
    when(jira.reviewIssue("MAIN-1")).thenReturn(issue("MAIN-1", "101", "Open",
        "New evidence DeadlockException after approval", "[RADPA-OTHER:old] fabricateddiagnosis"));
    when(jira.supportReviewCandidates(eq("MAIN-1"), anyList(), anyList())).thenAnswer(call -> {
      assertThat(call.<List<String>>getArgument(2)).contains("deadlockexception").doesNotContain("fabricateddiagnosis");
      return List.of("OTHER-2");
    });
    when(jira.reviewIssue("OTHER-2")).thenReturn(issue("OTHER-2", "102", "Closed", "Internal resolution"));
    when(ai.reviewJiraTicket(any(), anyList())).thenReturn(new TicketReview("Summary", "", List.of(
        new RelatedIssue("OTHER-2", "Unproved match", "", "Internal resolution", "Never existed in current", SimilarityDecision.SIMILAR))));
    assertThat(review.analyze(jira, new RadpaService.JiraReference("MAIN-1", "101")).similar())
        .extracting(JiraTicketReview.Match::key).containsExactly("OTHER-2");
  }

  @Test
  void oversizedEvidenceFailsExplicitlyInsteadOfClaimingThereAreNoSimilarIssues() {
    var ai = mock(OpenAiPreparedClient.class);
    var jira = mock(AtlassianJiraReader.class);
    var review = new JiraTicketReview(ai, new ObjectMapper(), "Closed");
    when(jira.reviewIssue("MAIN-1")).thenReturn(issue("MAIN-1", "101", "Open", "x".repeat(100_001)));
    assertThatThrownBy(() -> review.analyze(jira, new RadpaService.JiraReference("MAIN-1", "101")))
        .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode().value()).isEqualTo(422));
    verifyNoInteractions(ai);
  }

  @Test
  void rejectedAndUncertainCandidatesCannotReachTheUiPublicationOrIssueLinks() {
    var ai = mock(OpenAiPreparedClient.class);
    var jira = mock(AtlassianJiraReader.class);
    var links = mock(JiraIssueLinks.class);
    var review = new JiraTicketReview(ai, new ObjectMapper(), "Closed");
    org.springframework.test.util.ReflectionTestUtils.setField(review, "issueLinks", links);
    when(jira.reviewIssue("MAIN-1")).thenReturn(issue("MAIN-1", "101", "Open"));
    when(jira.supportReviewCandidates(eq("MAIN-1"), anyList(), anyList()))
        .thenReturn(List.of("OTHER-2", "OTHER-3", "OTHER-4", "OTHER-5"));
    for (int i = 2; i <= 5; i++) when(jira.reviewIssue("OTHER-"+i))
        .thenReturn(issue("OTHER-"+i, "10"+i, "Closed", "Internal resolution"));
    when(ai.reviewJiraTicket(any(), anyList())).thenReturn(new TicketReview("Summary", "", List.of(
        new RelatedIssue("OTHER-2", "عملیات مشابه", "", "Internal resolution", "Gateway cannot open request", SimilarityDecision.SIMILAR),
        new RelatedIssue("OTHER-3", "مشابه نیست", "", "Internal resolution", "Gateway cannot open request", SimilarityDecision.NOT_SIMILAR),
        new RelatedIssue("OTHER-4", "شواهد ناکافی", "", "Internal resolution", "Gateway cannot open request", SimilarityDecision.INSUFFICIENT_EVIDENCE),
        new RelatedIssue("OTHER-5", "بدون تصمیم", "", "Internal resolution", "Gateway cannot open request"))));
    var result = review.analyze(jira, new RadpaService.JiraReference("MAIN-1", "101"));
    assertThat(result.similar()).extracting(JiraTicketReview.Match::key).containsExactly("OTHER-2");
    when(links.ensure(jira, "MAIN-1", "101", "OTHER-2", "tester")).thenReturn(true);
    assertThat(review.publish(jira, result, "tester")).isTrue();
    verify(links).ensure(jira, "MAIN-1", "101", "OTHER-2", "tester");
    verifyNoMoreInteractions(links);
    verify(jira).publishReviewNote(eq("MAIN-1"), endsWith(":similar]"), argThat(body ->
        body.contains("OTHER-2") && !body.contains("OTHER-3") && !body.contains("OTHER-4") && !body.contains("OTHER-5")));
  }

  @Test
  void allRejectedCandidatesReturnAnEmptyListAndCreateNoLinks() {
    var ai = mock(OpenAiPreparedClient.class);
    var jira = mock(AtlassianJiraReader.class);
    var links = mock(JiraIssueLinks.class);
    var review = new JiraTicketReview(ai, new ObjectMapper(), "Closed");
    org.springframework.test.util.ReflectionTestUtils.setField(review, "issueLinks", links);
    when(jira.reviewIssue("MAIN-1")).thenReturn(issue("MAIN-1", "101", "Open"));
    when(jira.supportReviewCandidates(eq("MAIN-1"), anyList(), anyList())).thenReturn(List.of("OTHER-2"));
    when(jira.reviewIssue("OTHER-2")).thenReturn(issue("OTHER-2", "102", "Closed", "Internal resolution"));
    when(ai.reviewJiraTicket(any(), anyList())).thenReturn(new TicketReview("Summary", "", List.of(
        new RelatedIssue("OTHER-2", "مشابه نیست", "", "Internal resolution", "Gateway cannot open request", SimilarityDecision.NOT_SIMILAR))));
    var result = review.analyze(jira, new RadpaService.JiraReference("MAIN-1", "101"));
    assertThat(result.similar()).isEmpty();
    assertThat(review.publish(jira, result)).isTrue();
    verifyNoInteractions(links);
    verify(jira).publishReviewNote(eq("MAIN-1"), endsWith(":similar]"), argThat(body -> !body.contains("OTHER-2")));
  }

  @Test
  void confirmedMatchWithNoQuotesCanBePublishedWithoutAnEmptyWitnessLabel() {
    var ai = mock(OpenAiPreparedClient.class);
    var jira = mock(AtlassianJiraReader.class);
    var review = new JiraTicketReview(ai, new ObjectMapper(), "Closed");
    when(jira.reviewIssue("MAIN-1")).thenReturn(issue("MAIN-1", "101", "Open"));
    when(jira.supportReviewCandidates(eq("MAIN-1"), anyList(), anyList())).thenReturn(List.of("OTHER-2"));
    when(jira.reviewIssue("OTHER-2")).thenReturn(issue("OTHER-2", "102", "Closed", "Internal resolution"));
    for (String quote : java.util.Arrays.asList("", null, "Rewritten evidence", "Internal")) {
      when(ai.reviewJiraTicket(any(), anyList())).thenReturn(new TicketReview("Summary", "", List.of(
          new RelatedIssue("OTHER-2", "Same operation and failure", "Invented fix", quote, null, SimilarityDecision.SIMILAR))));
      var result = review.analyze(jira, new RadpaService.JiraReference("MAIN-1", "101"));
      assertThat(result.similar()).singleElement().satisfies(match -> {
        assertThat(match.sourceQuote()).isEqualTo("Internal".equals(quote) ? "Internal" : "");
        assertThat(match.resolution()).isEmpty();
      });
      assertThat(review.publish(jira, result)).isTrue();
    }
    verify(jira, atLeastOnce()).publishReviewNote(eq("MAIN-1"), endsWith(":similar]"), argThat(body ->
        body.contains("OTHER-2") && !body.contains("شاهد ثبت‌شده:") && !body.contains("Invented fix")));
  }

  private static ReviewIssue typedIssue(String key, String type, String status, boolean closed) {
    var url = URI.create("https://jira.example.test/browse/" + key);
    return new ReviewIssue(new IntakeIssue(key, new Summary(key, "Invoice save timeout", status,
        "", "", type, "", "", List.of(), url, closed), "Saving an approved invoice fails",
        "1", closed, List.of(), url, "service_desk"), List.of("Observed after approval"));
  }

  private static ReviewIssue issue(String key, String id, String status, String... comments) {
    return new ReviewIssue(new IntakeIssue(id, new Summary(key, "Gateway timeout", status),
        "Gateway cannot open request", "1", false, List.of(),
        URI.create("https://jira.example.test/browse/" + key), "service_desk"), List.of(comments));
  }
}
