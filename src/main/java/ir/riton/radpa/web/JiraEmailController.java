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
@RequestMapping("/api/jira-email")
public final class JiraEmailController {
  private final JiraEmailNotifications notifications;

  public JiraEmailController(JiraEmailNotifications notifications) {
    this.notifications = notifications;
  }

  @GetMapping("/settings")
  Settings get(HttpServletRequest request) {
    return new Settings(notifications.configured(), notifications.preferences(username(request)));
  }

  @PutMapping("/settings")
  Settings save(@RequestBody Preferences preferences, HttpServletRequest request) {
    return new Settings(notifications.configured(), notifications.save(username(request), preferences));
  }

  @GetMapping("/deliveries")
  java.util.List<JiraEmailNotifications.DeliveryView> deliveries(HttpServletRequest request) {
    return notifications.deliveries(username(request));
  }

  @org.springframework.web.bind.annotation.PostMapping("/deliveries/{issueId}/reconcile")
  java.util.List<JiraEmailNotifications.DeliveryView> reconcile(
      @org.springframework.web.bind.annotation.PathVariable String issueId,
      @RequestBody Reconcile command,HttpServletRequest request) {
    notifications.reconcile(username(request),issueId,command.sent());
    return notifications.deliveries(username(request));
  }
  public record Reconcile(boolean sent) {}

  private static String username(HttpServletRequest request) {
    return (String) request.getSession(false).getAttribute(SessionController.USERNAME);
  }

  public record Settings(boolean configured, Preferences preferences) {}
}
