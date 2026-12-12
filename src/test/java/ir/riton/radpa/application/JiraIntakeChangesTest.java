package ir.riton.radpa.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import ir.riton.radpa.domain.*;
import ir.riton.radpa.integration.jira.JiraIntakeReader.*;
import ir.riton.radpa.integration.jira.JiraReader.Summary;
import ir.riton.radpa.persistence.*;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JiraIntakeChangesTest {
  TicketRepository tickets = mock(TicketRepository.class);
  KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
  SettingsRepository settings = mock(SettingsRepository.class);
  Ticket stored;
  RadpaService service;
  JiraHandoverOutboxRepository handovers = mock(JiraHandoverOutboxRepository.class);

  @BeforeEach
  void setup() {
    when(settings.lockSettings()).thenReturn(Optional.of(new Settings()));
    when(tickets.findByJiraIssueId("100")).thenAnswer(call -> Optional.ofNullable(stored));
    when(tickets.save(any())).thenAnswer(call -> stored = call.getArgument(0));
    var k = new Knowledge();
    k.id = "evidence";
    k.title = "خطای ذخیره پرونده";
    k.problem = k.title;
    k.verified = true;
    k.sourceQuote = "برای بررسی نمونه رخداد لازم بود.";
    k.matchTerms = List.of("ذخیره پرونده");
    k.requirements = List.of("sample");
    when(knowledge.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(k));
    var sources = new JiraSourceCache();
    var intake =
        new JiraIntakeService(
            tickets,
            knowledge,
            settings,
            mock(JiraClosureReviews.class),
            handovers,
            sources,
            List.of("Highest"));
    service =
        new RadpaService(
            tickets,
            knowledge,
            settings,
            List.of(),
            "atlassian",
            true,
            intake,
            sources,
            mock(DemoAdministration.class),
            mock(TicketDeadlines.class));
  }

  @Test
  void highestPriorityNeverWaitsForMissingInformation() {
    service.receiveJira(issue("Highest", "", List.of()), false);
    assertThat(stored.urgent).isTrue();
    assertThat(stored.phase).isEqualTo("support");
    assertThat(stored.deadline).isNull();
    assertThat(stored.comments).isEmpty();
  }

  @Test
  void editsAndDeletedRepliesAreReevaluatedButIdenticalPollsAreNoOps() {
    service.receiveJira(issue("Medium", "", List.of()), false);
    assertThat(stored.phase).isEqualTo("waiting");
    service.receiveJira(issue("Medium", "\nنمونه رخداد: synthetic", List.of()), false);
    assertThat(stored.phase).isEqualTo("ready");
    assertThat(stored.fields).containsEntry("sample", "synthetic");
    int events = stored.events.size();
    service.receiveJira(issue("Medium", "\nنمونه رخداد: synthetic", List.of()), false);
    assertThat(stored.events).hasSize(events);
    service.receiveJira(
        issue(
            "Medium",
            "",
            List.of(new CustomerReply("reply", "user", "نمونه رخداد: reply-value", Instant.EPOCH))),
        false);
    assertThat(stored.fields).containsEntry("sample", "reply-value");
    service.receiveJira(issue("Medium", "", List.of()), false);
    assertThat(stored.fields).doesNotContainKey("sample");
    assertThat(stored.phase).isEqualTo("waiting");
  }

  @Test
  void jiraTimerStartsAtSuccessfulClarificationAndResetsOnlyForFreshContent() {
    service.receiveJira(issue("Medium", "", List.of()), false);
    assertThat(stored.deadline).isNull();
    String first = stored.jiraContentHash;
    var receipt = new JiraCustomerMessages.WaitReceipt(first, 100_000);
    service.confirmJiraClarification("100", receipt);
    assertThat(stored.deadline).isEqualTo(100_000 + 30 * 60_000L);
    int events = stored.events.size();
    service.confirmJiraClarification("100", receipt);
    assertThat(stored.events).hasSize(events);
    service.receiveJira(issue("Medium", "توضیح تازه بدون نمونه", List.of()), false);
    assertThat(stored.deadline).isNull();
    service.confirmJiraClarification("100", receipt);
    assertThat(stored.deadline).isNull();
    service.confirmJiraClarification(
        "100", new JiraCustomerMessages.WaitReceipt(stored.jiraContentHash, 200_000));
    assertThat(stored.deadline).isEqualTo(200_000 + 30 * 60_000L);
  }

  @Test
  void aFreshReplyBeforeRemoteHandoverCancelsTheExpiredSnapshot() {
    service.receiveJira(issue("Medium", "", List.of()), false);
    stored.deadline = 1000L;
    stored.waitingSince = 0L;
    assertThat(new Workflow().expire(stored, 1000L)).isTrue();
    when(handovers.hasUndelivered("100")).thenReturn(true);
    service.receiveJira(issue("Medium", "پاسخ جزئی تازه بدون نمونه رخداد", List.of()), false);
    assertThat(stored.followupClosed).isFalse();
    assertThat(stored.phase).isEqualTo("waiting");
    assertThat(stored.deadline).isNull();
    verify(handovers).cancel("100");
  }

  @Test
  void sourceEditsDoNotTakeOwnershipFromTheSpecialist() {
    service.receiveJira(issue("Medium", "", List.of()), false);
    new Workflow().start(stored, 1);
    var comments = List.copyOf(stored.comments);
    service.receiveJira(issue("Highest", "\nنمونه رخداد: changed", List.of()), false);
    assertThat(stored.phase).isEqualTo("handling");
    assertThat(stored.fields).isEmpty();
    assertThat(stored.comments).isEqualTo(comments);
    assertThat(stored.suggestions).isNotEmpty();
  }

  @Test
  void moduleTruncationPreservesUnicodePairsAfterIntakeExtraction() {
    service.receiveJira(issue("Medium", "\nProduct: " + "a".repeat(99) + "😀", List.of()), false);
    assertThat(stored.module).isEqualTo("a".repeat(99));
  }

  static IntakeIssue issue(String priority, String extra, List<CustomerReply> replies) {
    var summary =
        new Summary(
            "TEST-1",
            "خطای ذخیره پرونده",
            "Open",
            "",
            priority,
            "Support",
            "",
            "",
            List.of(),
            URI.create("https://jira.example.test/browse/TEST-1"),
            false);
    return new IntakeIssue(
        "100",
        summary,
        "خطای ذخیره پرونده" + extra,
        "1",
        false,
        replies,
        summary.browseUrl(),
        "service_desk");
  }
}
