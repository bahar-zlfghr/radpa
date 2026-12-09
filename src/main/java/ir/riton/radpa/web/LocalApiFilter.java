package ir.riton.radpa.web;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import ir.riton.radpa.persistence.UserAccountRepository;
import java.io.IOException;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Enforces the analyst session and the same-origin write contract for the local API. */
@Component
public class LocalApiFilter extends OncePerRequestFilter {
  @Autowired private UserAccountRepository users;
  @Value("${radpa.auth.mode:local}") private String authMode;

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    response.setHeader("X-Content-Type-Options", "nosniff");
    response.setHeader("Referrer-Policy", "same-origin");
    response.setHeader(
        "Content-Security-Policy",
        "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; font-src 'self';"
            + " img-src 'self' data:; connect-src 'self'; object-src 'none'; base-uri 'none';"
            + " frame-ancestors 'none'");
    String path = request.getServletPath();
    if (path.isEmpty()) path = request.getRequestURI().substring(request.getContextPath().length());
    if (path.startsWith("/api/")) {
      response.setHeader("Cache-Control", "no-store");
      if (!Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod())
          && !"mvp".equals(request.getHeader("X-Radpa-Client"))) {
        response.setStatus(403);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"message\":\"درخواست از رابط ردپا ارسال نشده است.\"}");
        return;
      }
      if (!Set.of("/api/health", "/api/session/status", "/api/session/login", "/api/session/logout").contains(path)) {
        HttpSession session = request.getSession(false);
        if (session == null || !Boolean.TRUE.equals(session.getAttribute(SessionController.SIGNED_IN))) {
          reject(response, 401, "برای ادامه وارد ردپا شوید.");
          return;
        }
        String role = (String) session.getAttribute(SessionController.ROLE);
        if (users != null && !"oidc".equals(authMode)) {
          String username = (String) session.getAttribute(SessionController.USERNAME);
          var account = username == null ? null : users.findById(username).orElse(null);
          if (account == null) {
            session.invalidate();
            reject(response, 401, "حساب کاربری دیگر فعال نیست؛ دوباره وارد شوید.");
            return;
          }
          role = account.role.name();
          session.setAttribute(SessionController.ROLE, role);
        }
        if (!allowed(path, request.getMethod(), role)) {
          reject(response, 403, "برای این عملیات دسترسی ندارید.");
          return;
        }
      }
    }
    chain.doFilter(request, response);
  }

  private static boolean allowed(String path, String method, String role) {
    if (path.startsWith("/api/admin/")) return "SYSTEM_ADMIN".equals(role);
    if ("SYSTEM_ADMIN".equals(role)) return true;
    if (path.equals("/api/settings") || path.equals("/api/demo/reset")
        || path.equals("/api/demo/advance")) return false;
    if (path.startsWith("/api/integrations/jira/")) {
      return !Set.of("/api/integrations/jira/preview", "/api/integrations/jira/publish")
          .contains(path) || "JIRA_PUBLISHER".equals(role);
    }
    if (path.matches("/api/knowledge/[^/]+/(review|revoke)"))
      return "KNOWLEDGE_REVIEWER".equals(role);
    if (path.equals("/api/evaluations") || path.startsWith("/api/evaluations/"))
      return "KNOWLEDGE_REVIEWER".equals(role);
    if (path.equals("/api/knowledge/import"))
      return Set.of("OPERATOR", "KNOWLEDGE_REVIEWER").contains(role);
    return Set.of("OPERATOR", "KNOWLEDGE_REVIEWER", "JIRA_PUBLISHER").contains(role);
  }

  private static void reject(HttpServletResponse response, int status, String message)
      throws IOException {
    response.setStatus(status);
    response.setContentType("application/json;charset=UTF-8");
    response.getWriter().write("{\"message\":\"" + message + "\"}");
  }
}
