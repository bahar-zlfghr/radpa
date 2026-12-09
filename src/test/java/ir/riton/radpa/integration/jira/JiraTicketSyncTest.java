package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import ir.riton.radpa.ai.OpenAiPreparedClient;
import ir.riton.radpa.domain.Model;
import ir.riton.radpa.domain.Ticket;

import ir.riton.radpa.persistence.TicketRepository;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:radpa-jira-sync;DB_CLOSE_DELAY=-1",
    "radpa.jira.poll-enabled=false",
    "radpa.openai.enabled=false"
})
class JiraTicketSyncTest {
  private static final JiraReply REPLY = new JiraReply("در سناریوی ساختگی، خطا در کدام مرحله از ذخیره رخ می‌دهد؟");
  private static final JiraHistory.Context CONTEXT = new JiraHistory.Context(List.of(), List.of(new JiraHistory.Signal(JiraQuestions.STEP, 1)), 1, true);
  private static final Set<String> LABELS = Set.of("radpa-test", "radpa-sanitized", "radpa-auto");
  private static final String ORIGINAL_TITLE = "آزمون ساختگی ردپا: خطا در ذخیرهٔ پیش‌نویس";
  private static final String EDITED_TITLE = "آزمون ساختگی ردپا: خطای ذخیرهٔ پیش‌نویس آزمایشی";
  private static final String V1 = "2026-12-08T22:44:28.926+0330";
  private static final String V2 = "2026-12-08T22:45:28.926+0330";
  private static final String V3 = "2026-12-08T22:46:28.926+0330";
  private static final String V4 = "2026-12-08T22:47:28.926+0330";

  @Autowired JiraIntakeStore store;
  @Autowired TicketRepository tickets;
  private final JiraHistory history = mock(JiraHistory.class);

  @Test
  void radpa5EditsKeepOneTicketAndTheFirstCommentAcrossRepeatedPolls() {
    var before = issue("10007", "RADPA-5", ORIGINAL_TITLE, "خطا رخ می‌دهد.", "new", "To Do", V1);
    var after = issue("10007", "RADPA-5", EDITED_TITLE, "خطای ساختگی هنگام ذخیرهٔ پیش‌نویس رخ می‌دهد.",
        "indeterminate", "In Progress", V2);
    var review = issue("10007", "RADPA-5", EDITED_TITLE, after.description(), "indeterminate", "In Review", V3);
    var reopened = issue("10007", "RADPA-5", EDITED_TITLE, after.description(), "new", "To Do", V4);
    var remote = new AtomicReference<>(before);
    var jira = mock(JiraCloudClient.class);
    var ai = mock(OpenAiPreparedClient.class);
    when(jira.configured()).thenReturn(true);
    when(history.context(any())).thenReturn(Optional.of(CONTEXT));
    when(jira.readableIssueIds(anyList())).thenAnswer(call -> Set.copyOf(call.<List<String>>getArgument(0)));
    when(jira.readPage(null)).thenAnswer(request -> new JiraCloudClient.IssuePage(List.of(remote.get()), null));
    when(jira.readIntakeIssue(before.id())).thenAnswer(request -> Optional.of(remote.get()));
    when(jira.findAutomationComment(before.id())).thenReturn(Optional.empty());
    when(jira.postAutomationComment(eq(before), eq(REPLY))).thenReturn("802");
    when(ai.jiraTriageConfigured()).thenReturn(true);
    when(ai.draftJiraReply(any())).thenReturn(new OpenAiPreparedClient.DraftResult(REPLY, false));
    var polling = new JiraIntakeScheduler(jira, store, history, ai, true, true);

    polling.poll();
    var original = local(before);
    assertThat(original.jiraCommentId).isEqualTo("802");
    original.comments.add(new Model.Comment("local-fixture", "پشتیبان", "human", "یادداشت ساختگی", 1, List.of()));
    tickets.saveAndFlush(original);

    remote.set(after);
    polling.poll();
    var edited = local(before);
    assertThat(edited.id).isEqualTo(original.id);
    assertThat(edited.title).isEqualTo(EDITED_TITLE);
    assertThat(edited.description).isEqualTo(after.description());
    assertThat(edited.jiraStatusName).isEqualTo("In Progress");
    assertThat(edited.phase).isEqualTo("handling");
    assertThat(edited.comments).extracting(Model.Comment::id).containsExactly("local-fixture");

    remote.set(review);
    polling.poll();
    int events = local(before).events.size();
    polling.poll();
    remote.set(before); // A stale search page must not roll the ticket back.
    polling.poll();
    assertThat(local(before).jiraStatusName).isEqualTo("In Review");
    assertThat(local(before).events).hasSize(events);

    remote.set(reopened);
    polling.poll();
    polling.poll();
    var finalTicket = local(before);
    assertThat(finalTicket.jiraStatusName).isEqualTo("To Do");
    assertThat(finalTicket.humanStarted).isTrue();
    assertThat(finalTicket.jiraCommentAttempted).isTrue();
    assertThat(finalTicket.jiraCommentId).isEqualTo("802");
    assertThat(tickets.findAllByOrderByCreatedAtDesc()).filteredOn(t -> before.key().equals(t.key))
        .extracting(t -> t.id).containsExactly(original.id);
    verify(jira, times(1)).postAutomationComment(any(), any());
    verify(ai, times(1)).draftJiraReply(any());
  }

  @Test
  void unavailableSyntheticTicketKeepsNotesAndBlocksCommentsEvenOnAStalePage() {
    var demo = issue("11060", "RADPA-160", "آزمون ساختگی دسترسی جیرا", "خطا رخ می‌دهد.", "new", "To Do", V1);
    var jira = mock(JiraCloudClient.class);
    var ai = mock(OpenAiPreparedClient.class);
    var visible = new AtomicReference<>(true);
    var reported = new AtomicReference<>(List.of(demo));
    when(jira.configured()).thenReturn(true);
    when(history.context(any())).thenReturn(Optional.of(CONTEXT));
    when(jira.readPage(null)).thenAnswer(call -> new JiraCloudClient.IssuePage(reported.get(), null));
    when(jira.readableIssueIds(anyList())).thenAnswer(call ->
        call.<List<String>>getArgument(0).stream()
            .filter(id -> !id.equals(demo.id()) || visible.get())
            .collect(java.util.stream.Collectors.toSet()));
    when(jira.issueIsReadable(demo.id())).thenAnswer(call -> visible.get());
    var polling = new JiraIntakeScheduler(jira, store, history, ai, true, true);

    polling.poll();
    var imported = local(demo);
    imported.comments.add(new Model.Comment("local-note", "پشتیبان", "human", "یادداشت ساختگی", 1, List.of()));
    imported.audit("رویداد ساختگی پیشین", 1, "human");
    tickets.saveAndFlush(imported);

    reported.set(List.of());
    polling.poll(); // Omission from the search results alone is insufficient.
    assertThat(local(demo).jiraUnavailable).isFalse();
    visible.set(false);
    polling.poll();
    var unavailable = local(demo);
    assertThat(unavailable.id).isEqualTo(imported.id);
    assertThat(unavailable.jiraUnavailable).isTrue();
    assertThat(unavailable.comments).extracting(Model.Comment::id).containsExactly("local-note");
    assertThat(unavailable.events).extracting(Model.Event::text)
        .contains("رویداد ساختگی پیشین", "تیکت دیگر در جیرا در دسترس نیست.");
    assertThat(store.claimPublication(demo.id(), REPLY)).isFalse();

    when(ai.jiraTriageConfigured()).thenReturn(true);
    reported.set(List.of(demo));
    polling.poll();
    polling.poll();
    assertThat(local(demo).jiraUnavailable).isTrue();
    assertThat(local(demo).events).hasSize(unavailable.events.size());
    verify(ai, never()).draftJiraReply(any());
    verify(jira, never()).postAutomationComment(any(), any());

    visible.set(true);
    polling.poll();
    assertThat(local(demo).jiraUnavailable).isFalse();
    assertThat(local(demo).events).hasSize(unavailable.events.size() + 1);
  }

  @Test
  void sameJiraCategoryKeepsTheLocalWaitingDeadline() {
    var first = issue("10999", "RADPA-99", "نمونهٔ تست", "شرح ساختگی", "new", "To Do", V1);
    var ticket = store.synchronizeIssue(first);
    ticket.phase = "waiting";
    ticket.queue = "awaiting";
    ticket.waitingSince = System.currentTimeMillis();
    ticket.deadline = ticket.waitingSince + 600_000;
    tickets.saveAndFlush(ticket);

    store.synchronizeIssue(issue(first.id(), first.key(), first.title(), "شرح ویرایش‌شدهٔ ساختگی",
        "new", "Open", V2));
    var updated = local(first);
    assertThat(updated.phase).isEqualTo("waiting");
    assertThat(updated.deadline).isEqualTo(ticket.deadline);
    assertThat(updated.jiraStatusName).isEqualTo("Open");
    assertThat(updated.description).isEqualTo("شرح ویرایش‌شدهٔ ساختگی");
  }

  private Ticket local(JiraCloudClient.IntakeIssue issue) {
    return tickets.findByJiraIssueId(issue.id()).orElseThrow();
  }

  private static JiraCloudClient.IntakeIssue issue(String id, String key, String title, String body,
      String category, String status, String updated) {
    return new JiraCloudClient.IntakeIssue(id, key, title, body, category, status, false, LABELS, updated, 1);
  }
}
