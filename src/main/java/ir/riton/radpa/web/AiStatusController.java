package ir.riton.radpa.web;

import ir.riton.radpa.ai.OpenAiPreparedClient;
import ir.riton.radpa.integration.jira.JiraHistory;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AiStatusController {
  private final OpenAiPreparedClient client;
  private final JiraHistory history;

  public AiStatusController(OpenAiPreparedClient client, JiraHistory history) {
    this.client = client;
    this.history = history;
  }

  @GetMapping("/api/ai/status")
  public Map<String, Object> status() {
    return client.status();
  }

  @PostMapping("/api/ai/demo")
  public Demo demo() {
    int total = history.indexedTickets();
    var match = history.demoContext();
    if (match.isEmpty()) {
      return new Demo(total, 0, "", "سابقهٔ مرتبط برای نمونه پیدا نشد.");
    }
    var context = match.get();
    if (!client.jiraTriageConfigured()) {
      return new Demo(total, context.relatedCases(), "", "کلید OpenAI تنظیم نشده است.");
    }
    var result = client.draftJiraReply(context);
    if (result.reply() == null) {
      return new Demo(total, context.relatedCases(), "", "مدل پیش‌نویس قابل نمایش برنگرداند.");
    }
    return new Demo(total, context.relatedCases(), result.reply().text(), "");
  }

  public record Demo(int indexedTickets, int relatedCases, String draft, String message) {}
}
