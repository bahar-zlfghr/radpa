package ir.riton.radpa.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/session")
public class SessionController {
  static final String SIGNED_IN = SessionController.class.getName() + ".SIGNED_IN";
  static final String USERNAME = SessionController.class.getName() + ".USERNAME";
  static final String ROLE = SessionController.class.getName() + ".ROLE";
  private final Map<String, Account> accounts;
  private final String authMode;

  public SessionController(
      @Value("${radpa.auth.system-admin.username:sysadmin}") String adminUsername,
      @Value("${radpa.auth.system-admin.password:}") String adminPassword,
      @Value("${radpa.auth.operator.username:operator}") String operatorUsername,
      @Value("${radpa.auth.operator.password:}") String operatorPassword,
      @Value("${radpa.auth.knowledge-reviewer.username:reviewer}") String reviewerUsername,
      @Value("${radpa.auth.knowledge-reviewer.password:}") String reviewerPassword,
      @Value("${radpa.auth.jira-publisher.username:publisher}") String publisherUsername,
      @Value("${radpa.auth.jira-publisher.password:}") String publisherPassword,
      @Value("${radpa.auth.mode:local}") String authMode) {
    this.authMode = authMode;
    accounts = Map.of(
        adminUsername, new Account("SYSTEM_ADMIN", passwordBytes(adminPassword)),
        operatorUsername, new Account("OPERATOR", passwordBytes(operatorPassword)),
        reviewerUsername, new Account("KNOWLEDGE_REVIEWER", passwordBytes(reviewerPassword)),
        publisherUsername, new Account("JIRA_PUBLISHER", passwordBytes(publisherPassword)));
  }

  @GetMapping("/status")
  Map<String, Object> status(HttpServletRequest request) {
    HttpSession session = request.getSession(false);
    boolean signedIn = session != null && Boolean.TRUE.equals(session.getAttribute(SIGNED_IN));
    return Map.of("configured", "oidc".equals(authMode)
            || accounts.values().stream().anyMatch(a -> a.password.length > 0),
        "signedIn", signedIn,
        "username", signedIn ? session.getAttribute(USERNAME) : "",
        "role", signedIn ? session.getAttribute(ROLE) : "",
        "loginMode", authMode);
  }

  @PostMapping("/login")
  ResponseEntity<Map<String, String>> login(@RequestBody Credentials credentials, HttpServletRequest request) {
    if ("oidc".equals(authMode)) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(Map.of("message", "برای ورود از حساب سازمانی استفاده کنید."));
    }
    if (accounts.values().stream().noneMatch(a -> a.password.length > 0)) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("message", "رمز ورود تنظیم نشده است. هنگام اجرای ردپا RADPA_LOGIN_PASSWORD را تنظیم کنید."));
    }
    String supplied = credentials.password();
    Account account = credentials.username() == null ? null : accounts.get(credentials.username());
    if (supplied == null || supplied.length() > 1024 || account == null
        || account.password.length == 0
        || !MessageDigest.isEqual(account.password, supplied.getBytes(StandardCharsets.UTF_8))) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(Map.of("message", "نام کاربری یا رمز عبور درست نیست."));
    }
    invalidate(request);
    HttpSession session = request.getSession();
    session.setAttribute(SIGNED_IN, true);
    session.setAttribute(USERNAME, credentials.username());
    session.setAttribute(ROLE, account.role);
    return ResponseEntity.ok(Map.of("username", credentials.username(), "role", account.role));
  }

  @PostMapping("/logout")
  Map<String, Boolean> logout(HttpServletRequest request) {
    invalidate(request);
    return Map.of("signedIn", false);
  }

  private static void invalidate(HttpServletRequest request) {
    HttpSession session = request.getSession(false);
    if (session != null) session.invalidate();
  }

  private static byte[] passwordBytes(String password) {
    return password.isBlank() || password.length() > 1024
        ? new byte[0] : password.getBytes(StandardCharsets.UTF_8);
  }

  private record Account(String role, byte[] password) {}

  record Credentials(String username, String password) {}
}
