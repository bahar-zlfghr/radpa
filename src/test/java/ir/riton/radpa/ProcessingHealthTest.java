package ir.riton.radpa;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import ir.riton.radpa.application.*;
import ir.riton.radpa.persistence.ProcessingHealthRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:sqlite::memory:",
      "radpa.scheduler-delay-ms=3600000",
      "radpa.jira.intake-enabled=false"
    })
class ProcessingHealthTest {
  @Autowired ProcessingHealth health;
  @Autowired ProcessingHealthRepository repository;
  @Autowired JdbcTemplate db;

  @Test
  void durableCheckpointsAndBacklogsContainOnlyOperationalMetadata() throws Exception {
    repository.completed("JIRA_INTAKE", true, 1000);
    assertThat(repository.checkpoints())
        .contains(new ProcessingHealthRepository.Checkpoint("JIRA_INTAKE", 1000L, null));
    repository.completed("JIRA_INTAKE", false, 2000);
    db.update(
        "INSERT INTO jira_event_inbox(event_hash,issue_key,state,available_at,received_at) VALUES"
            + " ('health-fixture','TEST-1','PENDING',0,0)");
    db.update(
        "INSERT INTO jira_training_delivery(issue_id,rule_id,state,body_hash,updated_at) VALUES"
            + " ('health-fixture','rule','POSTING','hash',0)");
    var snapshot = health.snapshot();
    assertThat(snapshot.backlog().eventsWaiting()).isEqualTo(1);
    assertThat(snapshot.backlog().unconfirmedWrites()).isEqualTo(1);
    assertThat(snapshot.automationState()).isEqualTo("DISABLED");
    assertThat(snapshot.checkpoints().getFirst().lastSuccessAt()).isEqualTo(1000L);
    assertThat(snapshot.checkpoints().getFirst().lastFailureAt()).isEqualTo(2000L);
    var serialized = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(snapshot);
    assertThat(serialized)
        .doesNotContain("TEST-1", "health-fixture", "token", "password", "username");
  }

  @Test
  void telemetryFailureCannotTurnASuccessfulJobIntoARetry() {
    var broken = mock(ProcessingHealthRepository.class);
    doThrow(new DataAccessResourceFailureException("private error"))
        .when(broken)
        .completed(anyString(), anyBoolean(), anyLong());
    assertThatCode(
            () ->
                new ProcessingCheckpoints(broken)
                    .completed(ProcessingCheckpoints.Processor.JIRA_INTAKE, true))
        .doesNotThrowAnyException();
  }
}
