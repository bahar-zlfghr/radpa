package ir.riton.radpa;

import static ir.riton.radpa.domain.ClosureReviewState.*;
import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.ClosureReviewState;
import org.junit.jupiter.api.Test;

class ClosureReviewStateTest {
  @Test
  void editableDraftsCannotSkipPublicationOrResumeAfterReopening() {
    assertThat(PENDING.canTransitionTo(DRAFT)).isTrue();
    assertThat(DRAFT.canTransitionTo(DRAFT)).isTrue();
    assertThat(DRAFT.canTransitionTo(SUBMITTED)).isTrue();
    assertThat(DRAFT.canTransitionTo(PUBLISHED)).isFalse();
    assertThat(REOPENED.canTransitionTo(DRAFT)).isFalse();
    assertThat(PUBLISHED.canTransitionTo(PUBLISHING)).isFalse();
    assertThat(SUBMITTED.canTransitionTo(DRAFT)).isFalse();
  }

  @Test
  void onlyPendingPublicationCanBeConfirmedOrRestoredAfterDefiniteRejection() {
    assertThat(SUBMITTED.canTransitionTo(PUBLISHING)).isTrue();
    assertThat(PUBLISHING.canTransitionTo(PUBLISHED)).isTrue();
    assertThat(PUBLISHING.canTransitionTo(SUBMITTED)).isTrue();
    assertThat(PUBLISHING.canTransitionTo(DRAFT)).isFalse();
    assertThat(PUBLISHING.canTransitionTo(PUBLISHING)).isFalse();
  }

  @Test
  void restRepresentationRemainsCompatibleWithExistingClients() throws Exception {
    var json = new ObjectMapper();
    for (var state : ClosureReviewState.values()) {
      assertThat(json.writeValueAsString(state)).isEqualTo("\"" + state.name() + "\"");
      assertThat(json.readValue("\"" + state.name() + "\"", ClosureReviewState.class))
          .isEqualTo(state);
    }
    assertThatThrownBy(() -> json.readValue("\"UNKNOWN\"", ClosureReviewState.class)).isNotNull();
  }
}
