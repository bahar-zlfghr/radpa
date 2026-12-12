package ir.riton.radpa.persistence;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.*;
import java.nio.file.Path;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class ProposalLifecycleTest {
  JdbcTemplate db;
  TrainingSuggestionRepository training;
  RecurringProposalRepository recurring;

  @BeforeEach
  void setup(@TempDir Path temp) {
    var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("lifecycle.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    db = new JdbcTemplate(source);
    training = new TrainingSuggestionRepository(db);
    recurring = new RecurringProposalRepository(db, new ObjectMapper());
  }

  @Test
  void aDismissedTrainingSuggestionCannotBeRevivedByAnOldReceiptOrAnotherOwner() {
    training.saveDraft("s", "analyst", "issue", "TEST-1", "rule", "content", "body", "hash");
    training.dismiss("analyst", "s");
    assertThatThrownBy(() -> training.setState(TrainingSuggestionState.SENT, "s", "analyst"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> training.setState(TrainingSuggestionState.NEW, "s", "other"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(db.queryForObject("SELECT state FROM jira_training_suggestions", String.class))
        .isEqualTo("DISMISSED");
  }

  @Test
  void unknownTrainingWritesCannotBeClaimedAgainAndConfirmedWritesCannotRegress() {
    assertThat(training.claimDelivery("issue", "rule", "hash")).isEqualTo(1);
    assertThat(training.claimDelivery("issue", "rule", "hash")).isZero();
    training.deliveryState("issue", "rule", TrainingDeliveryState.SENT);
    assertThatThrownBy(
            () -> training.deliveryState("issue", "rule", TrainingDeliveryState.REJECTED))
        .isInstanceOf(IllegalStateException.class);
    assertThat(training.claimDelivery("issue", "rule", "hash")).isZero();
    assertThat(training.delivery("issue", "rule").orElseThrow().state())
        .isEqualTo(TrainingDeliveryState.SENT);
  }

  @Test
  void onlyADefiniteTrainingRejectionAllowsAnotherAttempt() {
    training.claimDelivery("issue", "rule", "hash");
    training.deliveryState("issue", "rule", TrainingDeliveryState.REJECTED);
    assertThat(training.claimDelivery("issue", "rule", "hash")).isEqualTo(1);
    assertThat(training.claimDelivery("issue", "rule", "hash")).isZero();
  }

  @Test
  void recurringProposalCannotBeDismissedDuringCreationOrRegressAfterCompletion() {
    recurring.saveDraft("p", "analyst", "scope", "product", List.of());
    recurring.claimCreation("p", "DEV", "analyst");
    recurring.markCreating("analyst", "p");
    assertThatThrownBy(() -> recurring.dismiss("analyst", "p"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(recurring.claimCreation("p", "DEV", "analyst")).isZero();
    recurring.completeCreation("DEV-1", "analyst", "p");
    assertThatThrownBy(() -> recurring.markCreating("analyst", "p"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> recurring.rejectCreation("analyst", "p"))
        .isInstanceOf(IllegalStateException.class);
    assertThat(recurring.list("analyst").getFirst().state())
        .isEqualTo(RecurringProposalState.CREATED);
    assertThat(recurring.receipt("p").orElseThrow().state())
        .isEqualTo(ImprovementDeliveryState.CREATED);
  }

  @Test
  void aDismissedRecurringProposalCannotBeCompleted() {
    recurring.saveDraft("p", "analyst", "scope", "product", List.of());
    recurring.dismiss("analyst", "p");
    assertThatThrownBy(() -> recurring.completeCreation("DEV-1", "analyst", "p"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(recurring.list("analyst").getFirst().state())
        .isEqualTo(RecurringProposalState.DISMISSED);
  }

  @Test
  void enumNamesKeepTheExistingJsonAndDatabaseRepresentation() throws Exception {
    var json = new ObjectMapper();
    assertThat(json.writeValueAsString(TrainingSuggestionState.POSTING)).isEqualTo("\"POSTING\"");
    assertThat(json.readValue("\"CREATING\"", RecurringProposalState.class))
        .isEqualTo(RecurringProposalState.CREATING);
    assertThatThrownBy(() -> json.readValue("\"UNKNOWN\"", TrainingDeliveryState.class))
        .isInstanceOf(com.fasterxml.jackson.core.JsonProcessingException.class);
  }
}
