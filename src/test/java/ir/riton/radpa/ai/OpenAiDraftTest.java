package ir.riton.radpa.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.integration.jira.JiraHistory;
import ir.riton.radpa.integration.jira.JiraQuestions;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OpenAiDraftTest {
  private final ObjectMapper json = new ObjectMapper();
  private final OpenAiPreparedClient client = new OpenAiPreparedClient(json, "test-key", "test-model", false);

  @Test
  void disabledClientDoesNotDraftOrExposeKey() {
    var context = new JiraHistory.Context(List.of(), List.of(new JiraHistory.Signal(JiraQuestions.STEP, 1)), 1, true);
    assertThat(client.draftJiraReply(context).reply()).isNull();
    assertThat(client.status().toString()).doesNotContain("test-key");
  }

  @Test
  void preservesGeneratedWordingAndRejectsUnsupportedOrUnsafeReplies() throws Exception {
    String draft = "در یک مثال ساختگی، مشکل دقیقاً در کدام مرحله دیده می‌شود؟";
    assertThat(client.parseJiraReply(response("STEP", draft), List.of("STEP")).reply().text()).isEqualTo(draft);
    assertThat(client.parseJiraReply(response("SAMPLE", draft), List.of("STEP")).reply()).isNull();
    assertThat(client.parseJiraReply(response("STEP", "لطفاً رمز عبور نمونه را اعلام می‌کنید؟"),
        List.of("STEP")).reply()).isNull();
  }

  private JsonNode response(String question, String text) throws Exception {
    return json.valueToTree(Map.of("status", "completed", "output", List.of(Map.of("content", List.of(
        Map.of("type", "output_text", "text", json.writeValueAsString(Map.of("question", question, "text", text))))))));
  }
}
