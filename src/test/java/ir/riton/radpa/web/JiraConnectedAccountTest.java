package ir.riton.radpa.web;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import ir.riton.radpa.integration.jira.JiraReviewAuthorization;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

class JiraConnectedAccountTest {
  @Test void onlyAnActiveSignedInGrantCanResolveAReader() {
    var authorization = mock(JiraReviewAuthorization.class);
    var connection = new JiraConnectedAccount(authorization);
    var request = new MockHttpServletRequest();
    assertStatus(() -> connection.connectedReader(request), 503);
    when(authorization.configured()).thenReturn(true);
    assertStatus(() -> connection.connectedReader(request), 428);
    var session = request.getSession();
    session.setAttribute(JiraConnectedAccount.ACCESS, new JiraReviewAuthorization.Grant("synthetic", Instant.now().plusSeconds(120)));
    assertStatus(() -> connection.connectedReader(request), 428);
    session.setAttribute(SessionController.SIGNED_IN, true);
    connection.connectedReader(request);
    verify(authorization,times(1)).reader(any());
    session.setAttribute(JiraConnectedAccount.ACCESS, new JiraReviewAuthorization.Grant("expired", Instant.now().minusSeconds(1)));
    assertStatus(() -> connection.connectedReader(request), 428);
    verify(authorization,times(1)).reader(any());
  }
  private void assertStatus(Runnable action,int status) {
    assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
        failure -> assertThat(failure.getStatusCode().value()).isEqualTo(status));
  }
}
