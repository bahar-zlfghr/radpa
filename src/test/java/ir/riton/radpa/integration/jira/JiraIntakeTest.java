package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import ir.riton.radpa.ai.OpenAiPreparedClient;
import ir.riton.radpa.domain.Ticket;

import ir.riton.radpa.persistence.TicketRepository.JiraAvailability;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

class JiraIntakeTest {
  private static final JiraReply REPLY = new JiraReply("در سناریوی ساختگی، خطا در کدام مرحله از ذخیره رخ می‌دهد؟");
  private static final JiraHistory.Context CONTEXT = new JiraHistory.Context(List.of(), List.of(new JiraHistory.Signal(JiraQuestions.STEP, 1)), 1, true);
  private static final Set<String> AUTO_LABELS = Set.of("radpa-test", "radpa-sanitized", "radpa-auto");
  private final JiraCloudClient jira = mock(JiraCloudClient.class);
  private final JiraIntakeStore store = mock(JiraIntakeStore.class);
  private final JiraHistory history = mock(JiraHistory.class);
  private final OpenAiPreparedClient ai = mock(OpenAiPreparedClient.class);

  @BeforeEach
  void configure() {
    when(jira.configured()).thenReturn(true);
    when(ai.jiraTriageConfigured()).thenReturn(true);
    when(history.context(any())).thenReturn(Optional.of(CONTEXT));
  }

  @Test
  void blankDemoIssueIsImportedAndOnlyApprovedQuestionIsSent() {
    var issue = issue("RADPA-12", "new", AUTO_LABELS, "v1");
    when(jira.readPage(null)).thenReturn(new JiraCloudClient.IssuePage(List.of(issue), "next-page"));
    var ticket = Ticket.create(issue.title(), "", "Jira Cloud", false, 1);
    when(store.synchronizeIssue(issue)).thenReturn(ticket);
    when(ai.draftJiraReply(CONTEXT))
        .thenReturn(new OpenAiPreparedClient.DraftResult(REPLY, false));
    when(jira.findAutomationComment(issue.id())).thenReturn(Optional.empty());
    when(jira.readIntakeIssue(issue.id())).thenReturn(Optional.of(issue));
    when(store.claimPublication(issue.id(), REPLY)).thenReturn(true);
    when(jira.postAutomationComment(issue, REPLY)).thenReturn("123");
    when(jira.readPage("next-page")).thenReturn(new JiraCloudClient.IssuePage(List.of(), null));

    var scheduler = new JiraIntakeScheduler(jira, store, history, ai, true, true);
    scheduler.poll();
    scheduler.poll();

    var order = inOrder(store, jira, ai);
    order.verify(store).synchronizeIssue(issue);
    order.verify(ai).draftJiraReply(CONTEXT);
    order.verify(store).claimPublication(issue.id(), REPLY);
    order.verify(jira).postAutomationComment(issue, REPLY);
    order.verify(store).recordPublication(issue.id(), "123", false);
    order.verify(jira).readPage("next-page");
  }

  @Test
  void manualPilotIsImportedButNeverSentToAiOrAutoCommented() {
    var issue = issue("RADPA-1", "new", AUTO_LABELS, "v1");
    when(jira.readPage(null)).thenReturn(new JiraCloudClient.IssuePage(List.of(issue), null));
    when(store.synchronizeIssue(issue)).thenReturn(Ticket.create("Pilot", "", "Jira Cloud", false, 1));
    new JiraIntakeScheduler(jira, store, history, ai, true, true).poll();
    verify(store).synchronizeIssue(issue);
    verifyNoInteractions(ai);
    verify(jira, never()).postAutomationComment(any(), any());
  }

  @Test
  void changedJiraStatusStopsTheWrite() {
    var issue = issue("RADPA-12", "new", AUTO_LABELS, "v1");
    when(jira.readPage(null)).thenReturn(new JiraCloudClient.IssuePage(List.of(issue), null));
    when(store.synchronizeIssue(issue)).thenReturn(Ticket.create("Synthetic", "", "Jira Cloud", false, 1));
    when(ai.draftJiraReply(any())).thenReturn(new OpenAiPreparedClient.DraftResult(REPLY, false));
    when(jira.findAutomationComment(issue.id())).thenReturn(Optional.empty());
    when(jira.readIntakeIssue(issue.id())).thenReturn(
        Optional.of(issue("RADPA-12", "indeterminate", AUTO_LABELS, "v2")));
    new JiraIntakeScheduler(jira, store, history, ai, true, true).poll();
    verify(store, never()).claimPublication(anyString(), any());
    verify(jira, never()).postAutomationComment(any(), any());
  }

  @Test
  void draftModeStoresTheSuggestionWithoutPublishing() {
    var issue = issue("RADPA-12", "new", AUTO_LABELS, "v1");
    when(jira.readPage(null)).thenReturn(new JiraCloudClient.IssuePage(List.of(issue), null));
    when(store.synchronizeIssue(issue)).thenReturn(Ticket.create("Synthetic", "", "Jira Cloud", false, 1));
    when(ai.draftJiraReply(any())).thenReturn(new OpenAiPreparedClient.DraftResult(REPLY, false));
    new JiraIntakeScheduler(jira, store, history, ai, true, false).poll();
    verify(store).recordReview(issue.id(), "v1:history-preview", REPLY);
    verify(jira, never()).postAutomationComment(any(), any());
  }

  @Test
  void outgoingAdfUsesAnApprovedPhraseAndNoTicketFields() {
    var builder = RestClient.builder().baseUrl("https://radpa-echo.atlassian.net");
    var server = MockRestServiceServer.bindTo(builder).build();
    server.expect(requestTo("https://radpa-echo.atlassian.net/rest/api/3/issue/10112/comment"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(jsonPath("$.body.content[0].content[0].text")
            .value(REPLY.comment()))
        .andExpect(jsonPath("$.body.content.length()").value(1))
        .andRespond(withSuccess("{\"id\":\"123\"}", MediaType.APPLICATION_JSON));
    var issue = new JiraCloudClient.IntakeIssue("10112", "RADPA-12", "private title", "private text",
        "new", "To Do", false, AUTO_LABELS, "v1", 1);
    assertThat(new JiraCloudClient(builder.build(), true)
        .postAutomationComment(issue, REPLY)).isEqualTo("123");
    server.verify();
  }

  @Test
  void intakeUsesRadpaSearchAndIgnoresHistoryEvenIfReturned() {
    var builder = RestClient.builder().baseUrl("https://radpa-echo.atlassian.net");
    var server = MockRestServiceServer.bindTo(builder).build();
    server.expect(requestTo("https://radpa-echo.atlassian.net/rest/api/3/search/jql"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(jsonPath("$.jql").value(org.hamcrest.Matchers.startsWith("project = RADPA")))
        .andExpect(jsonPath("$.nextPageToken").value("cursor"))
        .andRespond(withSuccess("""
            {"issues":[
              {"id":"10112","key":"RADPA-12","fields":{"summary":"Synthetic","labels":[],
                "description":{"type":"doc","content":[
                  {"type":"paragraph","content":[{"type":"text","text":"Line one"}]},
                  {"type":"paragraph","content":[{"type":"text","text":"Line two"}]}]},
                "created":"2026-12-08T09:00:00.000+0330"}},
              {"id":"10113","key":"RADPA-13","fields":{"labels":["radpa-history"]}}
            ],"isLast":false,"nextPageToken":"following"}""", MediaType.APPLICATION_JSON));
    var page = new JiraCloudClient(builder.build(), true).readPage("cursor");
    assertThat(page.issues()).hasSize(1);
    assertThat(page.issues().getFirst().description()).isEqualTo("Line one\nLine two");
    assertThat(page.nextPageToken()).isEqualTo("following");
    server.verify();
  }

  @Test
  void checksAvailabilityInBulkAndSeparatesDirectNotFoundFromRateLimiting() {
    String host = "https://radpa-echo.atlassian.net";
    var builder = RestClient.builder().baseUrl(host);
    var server = MockRestServiceServer.bindTo(builder).build();
    server.expect(requestTo(host + "/rest/api/3/issue/bulkfetch"))
        .andExpect(method(HttpMethod.POST)).andExpect(jsonPath("$.issueIdsOrKeys[1]").value("10113"))
        .andExpect(jsonPath("$.fields[0]").value("updated"))
        .andRespond(withSuccess("""
            {"issues":[{"id":"10112"},{"id":"10113","fields":{"deleted":true}}]}
            """, MediaType.APPLICATION_JSON));
    String lookup = host + "/rest/api/3/issue/10113?fields=updated";
    server.expect(requestTo(lookup)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
    server.expect(requestTo(lookup)).andRespond(withStatus(HttpStatus.NOT_FOUND));
    var client = new JiraCloudClient(builder.build(), true);
    assertThat(client.readableIssueIds(List.of("10112", "10113"))).containsExactly("10112");
    assertThatThrownBy(() -> client.issueIsReadable("10113"))
        .isInstanceOfSatisfying(ResponseStatusException.class,
            error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
    assertThat(client.issueIsReadable("10113")).isFalse();
    server.verify();
  }

  @Test
  void limitsDirectLookupsAndResumesAtTheNextId() {
    var batch = IntStream.rangeClosed(1000, 1049).mapToObj(number -> {
      var entry = mock(JiraAvailability.class);
      when(entry.getIssueId()).thenReturn(Integer.toString(number));
      return entry;
    }).toList();
    when(store.availabilityBatch("", 50)).thenReturn(batch);
    when(store.availabilityBatch("1004", 50)).thenReturn(batch.subList(5, 50));
    when(jira.readPage(null)).thenReturn(new JiraCloudClient.IssuePage(List.of(), null));
    when(jira.readableIssueIds(anyList())).thenReturn(Set.of());
    var polling = new JiraIntakeScheduler(jira, store, history, ai, true, true);

    polling.poll();
    verify(jira, times(5)).issueIsReadable(anyString());
    verify(jira, never()).issueIsReadable("1005");
    polling.poll();
    verify(jira, times(10)).issueIsReadable(anyString());
    verify(jira).issueIsReadable("1005");
    verify(jira, never()).issueIsReadable("1010");
    verify(store).recordAvailability("1009", true);
  }

  private JiraCloudClient.IntakeIssue issue(String key, String status, Set<String> labels, String updated) {
    return new JiraCloudClient.IntakeIssue("10112", key, "Synthetic", "", status, status, false, labels, updated, 1);
  }
}
