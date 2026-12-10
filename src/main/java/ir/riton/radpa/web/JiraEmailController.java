package ir.riton.radpa.web;

import ir.riton.radpa.application.JiraEmailNotifications;
import ir.riton.radpa.application.JiraEmailNotifications.Preferences;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/jira-email/settings")
public final class JiraEmailController {
  private final JiraEmailNotifications notifications;

  public JiraEmailController(JiraEmailNotifications notifications) {
    this.notifications = notifications;
  }

  @GetMapping
  Settings get(HttpServletRequest request) {
    return new Settings(notifications.configured(), notifications.preferences(username(request)));
  }

  @PutMapping
  Settings save(@RequestBody Preferences preferences, HttpServletRequest request) {
    return new Settings(notifications.configured(), notifications.save(username(request), preferences));
  }

  private static String username(HttpServletRequest request) {
    return (String) request.getSession(false).getAttribute(SessionController.USERNAME);
  }

  public record Settings(boolean configured, Preferences preferences) {}
}
