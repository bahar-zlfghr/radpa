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
    db.update("INSERT INTO jira_customer_message_delivery "
        + "(issue_id,kind,reply_id,status,target_status,updated_at) VALUES ('100','ACKNOWLEDGEMENT','','COMPLETE','Review',0)");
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
    assertThat(messages.latestClarification("100").postedAt()).isGreaterThan(System.currentTimeMillis()-10_000);
    verify(jira, times(1)).publishCustomerMessage(anyString(), anyString());
    assertThat(db.queryForObject("SELECT reconciled_by FROM jira_customer_message_delivery WHERE kind = 'CLARIFICATION'", String.class))
        .isEqualTo("analyst");
  }

  @Test void insufficientEvidenceAllowsOnlyReceiptAcknowledgementNotAGuessedClarification(@TempDir Path temp) {
    var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("draft.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    var messages = new JiraCustomerMessages(new JdbcTemplate(source), "Review", "Waiting");
    var issue = JiraIntakeChangesTest.issue("Medium", "", List.of());
    var analysis = new JiraTicketReview.Analysis(issue, "summary", "", List.of(), "r");
    assertThat(messages.draft("analyst", analysis).key().kind()).isEqualTo(JiraCustomerMessages.Kind.ACKNOWLEDGEMENT);
    new JdbcTemplate(source).update("INSERT INTO jira_customer_message_delivery "
        + "(issue_id,kind,reply_id,status,target_status,updated_at) VALUES ('100','ACKNOWLEDGEMENT','','COMPLETE','Review',0)");
    assertThat(messages.draft("analyst", analysis)).isNull();
  }

  @Test void automaticAcknowledgementPrecedesClarificationAndReplaysSendNeither(@TempDir Path temp) {
    var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("sequence.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    var db = new JdbcTemplate(source);
    var messages = new JiraCustomerMessages(db, "Review", "Waiting");
    messages.savePreferences("analyst", new JiraCustomerMessages.Preferences(
        new JiraCustomerMessages.Policy(JiraCustomerMessages.Mode.AUTOMATIC, "در دست بررسی است."),
        new JiraCustomerMessages.Policy(JiraCustomerMessages.Mode.AUTOMATIC, "لطفاً {question}")));
    var issue = JiraIntakeChangesTest.issue("Medium", "", List.of());
    var analysis = new JiraTicketReview.Analysis(issue, "summary", "نمونه را اعلام کنید.", List.of(), "r",
        false, JiraTicketReview.Readiness.INCOMPLETE);
    var jira = mock(AtlassianJiraReader.class);
    when(jira.reviewIssue("TEST-1")).thenReturn(new AtlassianJiraReader.ReviewIssue(issue, List.of()));
    when(jira.publishCustomerMessage(anyString(), anyString())).thenReturn(true);
    var tickets = mock(RadpaService.class);
    var coordinator = new JiraMessageCoordinator(tickets, messages);
    assertThat(coordinator.advance(jira, "analyst", "local", analysis).message().status())
        .isEqualTo(JiraCustomerMessages.Status.COMPLETE);
    var order = inOrder(jira);
    order.verify(jira).publishCustomerMessage("TEST-1", "در دست بررسی است.");
    order.verify(jira).transitionCustomerMessage("TEST-1", "100", "Review");
    order.verify(jira).publishCustomerMessage("TEST-1", "لطفاً نمونه را اعلام کنید.");
    assertThat(messages.latestClarification("100").postedAt()).isPositive();
    coordinator.advance(jira, "analyst", "local", analysis);
    verify(jira, times(2)).publishCustomerMessage(anyString(), anyString());
  }

  @Test void humanHandlingReturnsTheReviewWithoutAttemptingAutomaticMessages() {
    var tickets=mock(RadpaService.class);var messages=mock(JiraCustomerMessages.class);
    when(tickets.jiraHumanStarted("100")).thenReturn(true);
    var jira=mock(AtlassianJiraReader.class);
    var source=JiraIntakeChangesTest.issue("Medium","",List.of());
    var result=new JiraMessageCoordinator(tickets,messages).advance(jira,"analyst","local",
        new JiraTicketReview.Analysis(source,"suggestions","",List.of(),"r"));
    assertThat(result.draft()).isNull();verifyNoInteractions(jira);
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
