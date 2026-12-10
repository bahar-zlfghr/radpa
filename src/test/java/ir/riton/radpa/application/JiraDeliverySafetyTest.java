package ir.riton.radpa.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import ir.riton.radpa.integration.jira.*;
import ir.riton.radpa.domain.Ticket;
import ir.riton.radpa.persistence.TicketRepository;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.client.RestClientException;

class JiraDeliverySafetyTest {
  @Test void uncertainPostIsReconciledByExactPublicCommentWithoutResending(@TempDir Path temp) {
    var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("reconcile.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    var db = new JdbcTemplate(source);
    var messages = new JiraCustomerMessages(db, "Review", "Waiting");
    var issue = JiraIntakeChangesTest.issue("Medium", "", List.of());
    var analysis = new JiraTicketReview.Analysis(issue, "summary", "سؤال مستند", List.of(), "revision",
        false, JiraTicketReview.Readiness.INCOMPLETE);
    var draft = messages.draft("analyst", analysis);
    var jira = mock(AtlassianJiraReader.class);
    when(jira.reviewIssue("TEST-1")).thenReturn(new AtlassianJiraReader.ReviewIssue(issue, List.of()));
    when(jira.publishCustomerMessage("TEST-1", draft.body())).thenThrow(new RestClientException("unknown"));
    assertThat(messages.send(jira, "TEST-1", draft, false, draft.body()).status())
        .isEqualTo(JiraCustomerMessages.Status.POSTING);
    assertThat(messages.send(jira, "TEST-1", draft, false, draft.body()).status())
        .isEqualTo(JiraCustomerMessages.Status.POSTING);
    var reference = new RadpaService.JiraReference("TEST-1", "100");
    assertThatThrownBy(() -> messages.reconcile(jira, reference, "analyst", "77", false)).isNotNull();
    db.update("UPDATE jira_customer_message_delivery SET updated_at = 0");
    when(jira.publicCommentBody("TEST-1", "77")).thenReturn("unrelated");
    assertThatThrownBy(() -> messages.reconcile(jira, reference, "analyst", "77", false)).isNotNull();
    when(jira.publicCommentBody("TEST-1", "77")).thenReturn(draft.body());
    assertThat(messages.reconcile(jira, reference, "analyst", "77", false).status())
        .isEqualTo(JiraCustomerMessages.Status.SENT);
    verify(jira, times(1)).publishCustomerMessage(anyString(), anyString());
    assertThat(db.queryForObject("SELECT reconciled_by FROM jira_customer_message_delivery", String.class))
        .isEqualTo("analyst");
  }

  @Test void insufficientEvidenceNeverCreatesAnAcknowledgementFromAnEmptyQuestion(@TempDir Path temp) {
    var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("draft.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    var messages = new JiraCustomerMessages(new JdbcTemplate(source), "Review", "Waiting");
    var issue = JiraIntakeChangesTest.issue("Medium", "", List.of());
    assertThat(messages.draft("analyst", new JiraTicketReview.Analysis(issue, "summary", "", List.of(), "r")))
        .isNull();
  }

  @Test void explicitStartAndLiveHumanStatusesBothBlockWrites() {
    var tickets = mock(TicketRepository.class);
    var t = Ticket.create("test", "", "", false, 1);
    when(tickets.findByJiraIssueId("100")).thenReturn(Optional.of(t));
    var guard = new JiraWriteGuard(tickets, "3,10004");
    guard.requireWritable("100", "1", false);
    t.humanStarted = true;
    assertThatThrownBy(() -> guard.requireWritable("100", "1", false)).isNotNull();
    t.humanStarted = false;
    assertThatThrownBy(() -> guard.requireWritable("100", "3", false)).isNotNull();
    assertThatThrownBy(() -> guard.requireWritable("100", "1", true)).isNotNull();
  }
}
