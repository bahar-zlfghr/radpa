package ir.riton.radpa.web;

import ir.riton.radpa.application.JiraDeskPreferences;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/jira-desk/preferences")
public final class JiraDeskPreferencesController {
  private final JiraDeskPreferences preferences;
  public JiraDeskPreferencesController(JiraDeskPreferences preferences) { this.preferences=preferences; }
  @GetMapping Map<String,String> get(HttpServletRequest request) { return preferences.get(username(request)); }
  @PutMapping Map<String,String> save(@RequestBody Map<String,String> filters,HttpServletRequest request) {
    return preferences.save(username(request),filters);
  }
  private String username(HttpServletRequest request) {
    return (String)request.getSession(false).getAttribute(SessionController.USERNAME);
  }
}
