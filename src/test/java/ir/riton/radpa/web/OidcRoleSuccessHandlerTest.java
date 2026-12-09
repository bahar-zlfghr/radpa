package ir.riton.radpa.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

class OidcRoleSuccessHandlerTest {
  private final OidcRoleSuccessHandler handler = new OidcRoleSuccessHandler(
      "groups", "radpa-admin", "radpa-operator", "radpa-reviewer", "radpa-publisher");

  @Test
  void mapsExactlyOneConfiguredGroupToTheSessionRole() throws Exception {
    var request = new MockHttpServletRequest();
    request.setContextPath("");
    var response = new MockHttpServletResponse();
    handler.onAuthenticationSuccess(request, response, oidcAuth(List.of("company-staff", "radpa-reviewer")));

    assertThat(response.getStatus()).isEqualTo(302);
    assertThat(response.getRedirectedUrl()).isEqualTo("/");
    assertThat(request.getSession(false).getAttribute(SessionController.SIGNED_IN)).isEqualTo(true);
    assertThat(request.getSession(false).getAttribute(SessionController.USERNAME)).isEqualTo("arash@example.test");
    assertThat(request.getSession(false).getAttribute(SessionController.ROLE)).isEqualTo("KNOWLEDGE_REVIEWER");
  }

  @Test
  void rejectsNoRoleOrMultipleRoleGroups() throws Exception {
    for (var groups : List.of(List.of("company-staff"), List.of("radpa-admin", "radpa-publisher"))) {
      var request = new MockHttpServletRequest();
      var existing = (MockHttpSession) request.getSession();
      existing.setAttribute("stale", true);
      var response = new MockHttpServletResponse();
      handler.onAuthenticationSuccess(request, response, oidcAuth(groups));
      assertThat(response.getStatus()).isEqualTo(403);
      assertThat(existing.isInvalid()).isTrue();
    }
  }

  private static Authentication oidcAuth(List<String> groups) {
    var user = mock(OidcUser.class);
    when(user.getClaims()).thenReturn(Map.of("groups", groups));
    when(user.getClaimAsString("preferred_username")).thenReturn("arash@example.test");
    when(user.getSubject()).thenReturn("subject-1");
    var authentication = mock(Authentication.class);
    when(authentication.getPrincipal()).thenReturn(user);
    return authentication;
  }
}
