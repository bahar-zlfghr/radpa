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
  private final String username;
  private final byte[] password;

  public SessionController(@Value("${radpa.auth.username:analyst}") String username,
      @Value("${radpa.auth.password:}") String password) {
    this.username = username;
    this.password = password.isBlank() || password.length() > 1024
        ? new byte[0] : password.getBytes(StandardCharsets.UTF_8);
  }

  @GetMapping("/status")
  Map<String, Boolean> status(HttpServletRequest request) {
    HttpSession session = request.getSession(false);
    return Map.of("configured", password.length > 0,
        "signedIn", session != null && Boolean.TRUE.equals(session.getAttribute(SIGNED_IN)));
  }

  @PostMapping("/login")
  ResponseEntity<Map<String, String>> login(@RequestBody Credentials credentials, HttpServletRequest request) {
    if (password.length == 0) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("message", "رمز ورود تنظیم نشده است. هنگام اجرای ردپا RADPA_LOGIN_PASSWORD را تنظیم کنید."));
    }
    String supplied = credentials.password();
    if (supplied == null || supplied.length() > 1024
        || !MessageDigest.isEqual(password, supplied.getBytes(StandardCharsets.UTF_8))
        || !username.equals(credentials.username())) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(Map.of("message", "نام کاربری یا رمز عبور درست نیست."));
    }
    invalidate(request);
    request.getSession().setAttribute(SIGNED_IN, true);
    return ResponseEntity.ok(Map.of("username", username));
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
