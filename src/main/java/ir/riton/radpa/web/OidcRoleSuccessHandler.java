package ir.riton.radpa.web;

import ir.riton.radpa.domain.RadpaRole;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

@Component
public class OidcRoleSuccessHandler implements AuthenticationSuccessHandler {
  private final String groupsClaim;
  private final Map<RadpaRole, String> roleGroups;

  public OidcRoleSuccessHandler(
      @Value("${radpa.auth.oidc.groups-claim:groups}") String groupsClaim,
      @Value("${radpa.auth.oidc.groups.system-admin:radpa-system-admin}") String systemAdmin,
      @Value("${radpa.auth.oidc.groups.operator:radpa-operator}") String operator,
      @Value("${radpa.auth.oidc.groups.knowledge-reviewer:radpa-knowledge-reviewer}") String reviewer,
      @Value("${radpa.auth.oidc.groups.jira-publisher:radpa-jira-publisher}") String publisher) {
    this.groupsClaim = groupsClaim;
    roleGroups = Map.of(
        RadpaRole.SYSTEM_ADMIN, systemAdmin,
        RadpaRole.OPERATOR, operator,
        RadpaRole.KNOWLEDGE_REVIEWER, reviewer,
        RadpaRole.JIRA_PUBLISHER, publisher);
  }

  @Override
  public void onAuthenticationSuccess(
      HttpServletRequest request, HttpServletResponse response, Authentication authentication)
      throws IOException, ServletException {
    if (!(authentication.getPrincipal() instanceof OidcUser user)) {
      response.sendError(HttpServletResponse.SC_FORBIDDEN);
      return;
    }
    var claims = user.getClaims();
    var groups = groups(claims.get(groupsClaim));
    List<RadpaRole> matched = roleGroups.entrySet().stream()
        .filter(entry -> groups.contains(entry.getValue()))
        .map(Map.Entry::getKey)
        .toList();
    if (matched.size() != 1) {
      request.getSession().invalidate();
      response.sendError(HttpServletResponse.SC_FORBIDDEN,
          "حساب سازمانی باید دقیقاً عضو یک گروه نقش ردپا باشد.");
      return;
    }
    String username = user.getClaimAsString("preferred_username");
    if (username == null || username.isBlank()) username = user.getSubject();
    var session = request.getSession(true);
    session.setAttribute(SessionController.SIGNED_IN, true);
    session.setAttribute(SessionController.USERNAME, username);
    session.setAttribute(SessionController.ROLE, matched.getFirst().name());
    response.sendRedirect(request.getContextPath() + "/");
  }

  private static List<String> groups(Object claim) {
    if (claim instanceof Collection<?> values)
      return values.stream().filter(String.class::isInstance).map(String.class::cast).toList();
    if (claim instanceof String value && !value.isBlank()) return List.of(value);
    return List.of();
  }
}
