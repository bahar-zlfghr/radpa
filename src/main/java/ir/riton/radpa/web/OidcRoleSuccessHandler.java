package ir.riton.radpa.web;

import ir.riton.radpa.domain.RadpaRole;
import ir.riton.radpa.application.RbacService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

@Component
public class OidcRoleSuccessHandler implements AuthenticationSuccessHandler {
  private final String groupsClaim;
  private final Map<RadpaRole, String> roleGroups;
  private final RbacService rbac;

  @Autowired
  public OidcRoleSuccessHandler(
      @Value("${radpa.auth.oidc.groups-claim:groups}") String groupsClaim,
      @Value("${radpa.auth.oidc.groups.system-admin:radpa-system-admin}") String systemAdmin,
      @Value("${radpa.auth.oidc.groups.operator:radpa-operator}") String operator,
      @Value("${radpa.auth.oidc.groups.knowledge-reviewer:radpa-knowledge-reviewer}") String reviewer,
      @Value("${radpa.auth.oidc.groups.jira-publisher:radpa-jira-publisher}") String publisher,
      RbacService rbac) {
    this.groupsClaim = groupsClaim;
    this.rbac = rbac;
    roleGroups = Map.of(
        RadpaRole.SYSTEM_ADMIN, systemAdmin,
        RadpaRole.OPERATOR, operator,
        RadpaRole.KNOWLEDGE_REVIEWER, reviewer,
        RadpaRole.JIRA_PUBLISHER, publisher);
  }

  public OidcRoleSuccessHandler(
      @Value("${radpa.auth.oidc.groups-claim:groups}") String groupsClaim,
      @Value("${radpa.auth.oidc.groups.system-admin:radpa-system-admin}") String systemAdmin,
      @Value("${radpa.auth.oidc.groups.operator:radpa-operator}") String operator,
      @Value("${radpa.auth.oidc.groups.knowledge-reviewer:radpa-knowledge-reviewer}") String reviewer,
      @Value("${radpa.auth.oidc.groups.jira-publisher:radpa-jira-publisher}") String publisher) {
    this(groupsClaim, systemAdmin, operator, reviewer, publisher, null);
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
    if (matched.isEmpty() || (rbac == null && matched.size() != 1)) {
      request.getSession().invalidate();
      response.sendError(HttpServletResponse.SC_FORBIDDEN,
          "حساب سازمانی باید دقیقاً عضو یک گروه نقش ردپا باشد.");
      return;
    }
    String displayName = user.getClaimAsString("preferred_username");
    if (displayName == null || displayName.isBlank()) displayName = user.getSubject();
    String username;
    try { username = rbac == null ? displayName : stableId(user); }
    catch (RuntimeException invalidIdentity) {
      request.getSession().invalidate();
      response.sendError(HttpServletResponse.SC_FORBIDDEN, "شناسهٔ حساب سازمانی معتبر نیست.");
      return;
    }
    if (rbac != null) {
      try {
        rbac.provisionOidc(username, displayName, matched.stream().map(Enum::name).toList());
      } catch (RuntimeException failure) {
        request.getSession().invalidate();
        response.sendError(HttpServletResponse.SC_FORBIDDEN, "حساب سازمانی قابل ثبت نیست.");
        return;
      }
    }
    var session = request.getSession(true);
    session.setAttribute(SessionController.SIGNED_IN, true);
    session.setAttribute(SessionController.USERNAME, username);
    session.setAttribute(SessionController.ROLE, rbac == null ? matched.getFirst().name()
        : rbac.snapshot(username).primaryRole());
    response.sendRedirect(request.getContextPath() + "/");
  }

  private static List<String> groups(Object claim) {
    if (claim instanceof Collection<?> values)
      return values.stream().filter(String.class::isInstance).map(String.class::cast).toList();
    if (claim instanceof String value && !value.isBlank()) return List.of(value);
    return List.of();
  }

  private static String stableId(OidcUser user) {
    String subject = user.getSubject();
    if (subject == null || subject.isBlank()) throw new IllegalArgumentException("OIDC subject missing");
    String issuer = user.getIssuer() == null ? "" : user.getIssuer().toString();
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256")
          .digest((issuer + "|" + subject).getBytes(StandardCharsets.UTF_8));
      return "oidc_" + HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 unavailable", ex);
    }
  }
}
