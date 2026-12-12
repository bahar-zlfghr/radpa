package ir.riton.radpa;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import ir.riton.radpa.application.RadpaService;
import ir.riton.radpa.domain.Ticket;
import ir.riton.radpa.persistence.JiraHandoverOutboxRepository;
import ir.riton.radpa.persistence.TicketRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:sqlite::memory:",
      "radpa.scheduler-delay-ms=3600000",
      "radpa.jira.intake-enabled=false"
    })
class DeadlineTransactionTest {
  @Autowired RadpaService service;
  @Autowired TicketRepository tickets;
  @MockBean JiraHandoverOutboxRepository handovers;

  @Test
  void failedOutboxEnqueueRollsBackTheExtractedDeadlineWorkflow() {
    var ticket = Ticket.create("Synthetic deadline", "", "A", false, 0);
    ticket.key = "TEST-ROLLBACK";
    ticket.jiraIssueId = "rollback-issue";
    ticket.phase = "waiting";
    ticket.deadline = 0L;
    ticket.missing = List.of("sample");
    tickets.saveAndFlush(ticket);
    doThrow(new IllegalStateException("synthetic outbox failure"))
        .when(handovers)
        .enqueue(eq("rollback-issue"), anyLong());
    assertThatThrownBy(service::expireDue).isInstanceOf(IllegalStateException.class);
    var restored = tickets.findById(ticket.id).orElseThrow();
    assertThat(restored.phase).isEqualTo("waiting");
    assertThat(restored.followupClosed).isFalse();
    assertThat(restored.deadline).isEqualTo(0L);
    verify(handovers).enqueue(eq("rollback-issue"), anyLong());
  }
}
