package ir.riton.radpa.web;

import ir.riton.radpa.persistence.UserAccountRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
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
  private final UserAccountRepository users;
  private final PasswordEncoder passwords;
  private final String authMode;

  public SessionController(
      UserAccountRepository users,
      PasswordEncoder passwords,
      @Value("${radpa.auth.mode:local}") String authMode) {
    this.users = users;
    this.passwords = passwords;
    this.authMode = authMode;
  }

  @GetMapping("/status")
  Map<String, Object> status(HttpServletRequest request) {
    HttpSession session = request.getSession(false);
    boolean signedIn = session != null && Boolean.TRUE.equals(session.getAttribute(SIGNED_IN));
    if (signedIn && !"oidc".equals(authMode)) {
      String username = (String) session.getAttribute(USERNAME);
      var account = username == null ? null : users.findById(username).orElse(null);
      if (account == null) {
        session.invalidate();
        signedIn = false;
      } else {
        session.setAttribute(ROLE, account.role.name());
      }
    }
    return Map.of("configured", "oidc".equals(authMode) || users.count() > 0,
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
    if (users.count() == 0) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("message", "حسابی تنظیم نشده است. هنگام اجرای ردپا برای حساب مدیر سیستم رمز عبور تعیین کنید."));
    }
    var account = credentials.username() == null ? null : users.findById(credentials.username()).orElse(null);
    String supplied = credentials.password();
    if (supplied == null || supplied.getBytes(StandardCharsets.UTF_8).length > 72 || account == null
        || !passwords.matches(supplied, account.passwordHash)) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(Map.of("message", "نام کاربری یا رمز عبور درست نیست."));
    }
    invalidate(request);
    HttpSession session = request.getSession();
    session.setAttribute(SIGNED_IN, true);
    session.setAttribute(USERNAME, account.username);
    session.setAttribute(ROLE, account.role.name());
    return ResponseEntity.ok(Map.of("username", account.username, "role", account.role.name()));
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

  record Credentials(String username, String password) {}
}
