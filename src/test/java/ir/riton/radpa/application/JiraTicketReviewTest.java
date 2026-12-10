package ir.riton.radpa.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.ai.OpenAiPreparedClient;
import ir.riton.radpa.ai.OpenAiPreparedClient.RelatedIssue;
import ir.riton.radpa.ai.OpenAiPreparedClient.TicketReview;
import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import ir.riton.radpa.integration.jira.AtlassianJiraReader.ReviewIssue;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.integration.jira.JiraReader.Summary;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;

class JiraTicketReviewTest {
  @Test
  void checksCandidateStatusAgainAndUsesOnlyReadCandidatesInTheOutput() {
    var ai = mock(OpenAiPreparedClient.class);
    var jira = mock(AtlassianJiraReader.class);
    var review = new JiraTicketReview(ai, new ObjectMapper(), "Closed,Customer Delivery");
    when(jira.reviewIssue("MAIN-1")).thenReturn(issue("MAIN-1", "101", "Open", "Remaining public reply"));
    when(jira.reviewCandidates(eq("MAIN-1"), eq(List.of("Closed", "Customer Delivery")), anyList()))
        .thenReturn(List.of("OTHER-2", "OTHER-3"));
    when(jira.reviewIssue("OTHER-2")).thenReturn(issue("OTHER-2", "102", "Closed", "Internal resolution"));
    when(jira.reviewIssue("OTHER-3")).thenReturn(issue("OTHER-3", "103", "Reopened", "Ineligible content"));
    when(ai.reviewJiraTicket(any(), anyList())).thenAnswer(call -> {
      List<OpenAiPreparedClient.ReviewContext> candidates = call.getArgument(1);
      assertThat(candidates).singleElement().satisfies(candidate -> {
        assertThat(candidate.key()).isEqualTo("OTHER-2");
        assertThat(candidate.comments()).containsExactly("Internal resolution");
      });
      return new TicketReview("Summary", "", List.of(new RelatedIssue("OTHER-2", "Same timeout", "Fix"),
          new RelatedIssue("OTHER-3", "Should not appear", "")));
    });

    var reference = new RadpaService.JiraReference("MAIN-1", "101");
    var result = review.analyze(jira, reference);
    when(jira.reviewIssue("MAIN-1")).thenReturn(issue("MAIN-1", "101", "Open", "Remaining public reply",
        "[RADPA-REVIEW:v1:" + result.revision() + ":overview]\nEarlier result"));
    assertThat(review.analyze(jira, reference).revision()).isEqualTo(result.revision());
    assertThat(result.similar()).extracting(JiraTicketReview.Match::key).containsExactly("OTHER-2");
    assertThat(review.publish(jira, result)).isTrue();
    verify(jira).publishReviewNote(eq("MAIN-1"), endsWith(":overview]"), contains("Summary"));
    verify(jira).publishReviewNote(eq("MAIN-1"), endsWith(":similar]"), contains("OTHER-2"));
  }

  private static ReviewIssue issue(String key, String id, String status, String... comments) {
    return new ReviewIssue(new IntakeIssue(id, new Summary(key, "Gateway timeout", status),
        "Gateway cannot open request", "1", false, List.of(),
        URI.create("https://jira.example.test/browse/" + key), "service_desk"), List.of(comments));
  }
}
