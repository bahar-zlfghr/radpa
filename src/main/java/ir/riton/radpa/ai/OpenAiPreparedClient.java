package ir.riton.radpa.ai;

import com.fasterxml.jackson.databind.*;
import ir.riton.radpa.integration.jira.JiraHistory;
import ir.riton.radpa.integration.jira.JiraReply;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The synthetic draft demo receives derived patterns from the local history. */
@Component
public class OpenAiPreparedClient {
  private static final Logger log = LoggerFactory.getLogger(OpenAiPreparedClient.class);
  private final ObjectMapper mapper;
  private final String key, model;
  private final boolean enabled;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

  public OpenAiPreparedClient(
      ObjectMapper mapper,
      @Value("${radpa.openai.api-key:}") String key,
      @Value("${radpa.openai.model:}") String model,
      @Value("${radpa.openai.enabled:false}") boolean enabled) {
    this.mapper = mapper;
    this.key = key;
    this.model = model;
    this.enabled = enabled;
  }

  public Map<String, Object> status() {
    return Map.of(
        "enabled",
        enabled,
        "keyConfigured",
        !key.isBlank(),
        "modelConfigured",
        !model.isBlank(),
        "wiredToWorkflow",
        jiraTriageConfigured(),
        "jiraTriageConfigured",
        jiraTriageConfigured(),
        "mode",
        jiraTriageConfigured() ? "jira-history-drafting" : "prepared-only");
  }

  public boolean jiraTriageConfigured() {
    return enabled && !key.isBlank() && !model.isBlank();
  }

  public DraftResult draftJiraReply(JiraHistory.Context context) {
    if (!jiraTriageConfigured() || context.questions().isEmpty()) return new DraftResult(null, false);
    var allowed = new ArrayList<>(context.questions().stream().map(signal -> signal.question().name()).toList());
    allowed.add("ABSTAIN");
    var schema = Map.of("type", "object", "additionalProperties", false,
        "required", List.of("question", "text"), "properties", Map.of(
            "question", Map.of("type", "string", "enum", allowed), "text", Map.of("type", "string")));
    try {
      var response = send(Map.of(
          "model", model, "store", false, "max_output_tokens", 400,
          "instructions", """
              Write exactly one clear Persian support follow-up sentence for a synthetic Jira QA ticket.
              Use the supplied technical topics and choose one of the historically supported missing
              information categories. A category with examples is supported; choose the one with the
              most examples when it fits the topics. ACTUAL means the observed behavior, STEP the
              action that reproduces it, EXPECTED the desired behavior, OCCURRED_AT approximate time,
              SAMPLE an anonymous example, and ERROR_ID the general kind of error without codes.
              Match the supplied formality and refer only to a fictitious test scenario. Use plain
              Persian letters and punctuation and end with the Persian question mark. Each question
              must be answerable without providing identities, contact details, secrets, or files.
              Select ABSTAIN with empty text only if no supplied category fits the topics.
              """,
          "input", mapper.writeValueAsString(context),
          "text", Map.of("format", Map.of("type", "json_schema", "strict", true,
              "name", "radpa_history_reply", "schema", schema))));
      return parseJiraReply(response, allowed);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Exception e) {
      log.warn("OpenAI drafting failed ({}).", e.getClass().getSimpleName());
    }
    return new DraftResult(null, true);
  }

  DraftResult parseJiraReply(JsonNode response, List<String> allowed) throws java.io.IOException {
    if (!"completed".equals(response.path("status").asText())) {
      log.warn("OpenAI drafting response was not completed.");
      return new DraftResult(null, true);
    }
    for (JsonNode item : response.path("output")) {
      for (JsonNode content : item.path("content")) {
        if ("refusal".equals(content.path("type").asText())) return new DraftResult(null, false);
        if (!"output_text".equals(content.path("type").asText())) continue;
        var draft = mapper.readTree(content.path("text").asText());
        String question = draft.path("question").asText();
        String text = draft.path("text").asText().strip();
        if (!allowed.contains(question) || "ABSTAIN".equals(question) || text.isEmpty()) {
          return new DraftResult(null, false);
        }
        try {
          return new DraftResult(new JiraReply(text), false);
        } catch (IllegalArgumentException unsafe) {
          return new DraftResult(null, false);
        }
      }
    }
    return new DraftResult(null, true);
  }

  public record DraftResult(JiraReply reply, boolean retryable) {}

  private JsonNode send(Map<String, Object> payload) throws java.io.IOException, InterruptedException {
    var req = HttpRequest.newBuilder(URI.create("https://api.openai.com/v1/responses"))
        .timeout(Duration.ofSeconds(20))
        .header("Authorization", "Bearer " + key)
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)))
        .build();
    var res = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() != 200) {
      log.warn("OpenAI drafting returned HTTP {}.", res.statusCode());
      return mapper.createObjectNode();
    }
    return mapper.readTree(res.body());
  }
}
