package ir.riton.radpa.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import ir.riton.radpa.application.JiraTicketReview;
import ir.riton.radpa.application.JiraCustomerMessages;
import ir.riton.radpa.application.RadpaService;
import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import ir.riton.radpa.integration.jira.JiraReviewAuthorization;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

class JiraReviewControllerTest {
  @Test
  void reviewRequiresAUserGrantAndRejectsAnUnboundOrReplayedCallback() {
    var authorization = mock(JiraReviewAuthorization.class);
    var review = mock(JiraTicketReview.class);
    var tickets = mock(RadpaService.class);
    var messages = mock(JiraCustomerMessages.class);
    var controller = new JiraReviewController(authorization, review, tickets, messages, new JiraConnectedAccount(authorization));
    var request = new MockHttpServletRequest();
    request.getSession().setAttribute(SessionController.SIGNED_IN, true);
    when(authorization.configured()).thenReturn(true);
    when(review.configured()).thenReturn(true);
    assertThatThrownBy(() -> controller.review("case-1", new JiraReviewController.ReviewCommand(0L), request))
        .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode().value()).isEqualTo(428));
    assertThatThrownBy(() -> controller.reviewFeature("MAIN-1", request))
        .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode().value()).isEqualTo(428));
    verifyNoInteractions(tickets);

    var expectedState = new AtomicReference<String>();
    when(authorization.authorize(anyString())).thenAnswer(call -> {
      expectedState.set(call.getArgument(0));
      return URI.create("https://auth.atlassian.com/authorize");
    });
    var grant = new JiraReviewAuthorization.Grant("delegated-token", Instant.now().plusSeconds(120));
    var jira = mock(AtlassianJiraReader.class);
    when(authorization.exchange("code")).thenReturn(grant);
    when(authorization.reader(grant)).thenReturn(jira);
    controller.connect("MAIN-1", request);
    controller.callback("invalid-state", "code", request);
    verify(authorization, never()).exchange(anyString());

    assertThat(controller.callback(expectedState.get(), "code", request).getHeaders().getLocation())
        .isEqualTo(URI.create("/?jira-review=connected#inbox/MAIN-1"));
    assertThat(controller.session(request)).containsEntry("connected", true);
    when(review.analyzeCompletedFeature(jira, "MAIN-1")).thenReturn(
        new JiraTicketReview.Analysis(null, "Feature review", "", List.of(), "revision", true));
    assertThat(controller.reviewFeature("MAIN-1", request).supportLinks()).isTrue();
    verifyNoInteractions(tickets, messages);
    verify(review, never()).publish(any(), any());
    controller.callback(expectedState.get(), "code", request);
    verify(authorization, times(1)).exchange("code");
    assertThat(controller.session(new MockHttpServletRequest())).containsEntry("connected", false);
  }
}
