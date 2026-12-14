package ir.riton.radpa.integration.jira;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Plain text at the use-case boundary; ADF for platform API v3 and strings for v2. */
final class JiraRichText {
  private JiraRichText() {}

  static Object body(String text, int apiVersion) {
    if (apiVersion == 2) return text;
    var paragraphs = Arrays.stream(text.split("\n", -1))
        .map(line -> Map.of("type", "paragraph", "content", line.isEmpty() ? List.of()
            : List.of(Map.of("type", "text", "text", line))))
        .toList();
    return Map.of("type", "doc", "version", 1, "content", paragraphs);
  }

  static String text(JsonNode body) {
    if (body.isTextual()) return body.textValue();
    var result = new StringBuilder();
    append(body, result);
    return result.toString().strip();
  }

  private static void append(JsonNode node, StringBuilder result) {
    String type = node.path("type").asText();
    switch (type) {
      case "text" -> result.append(node.path("text").asText());
      case "mention", "emoji", "status" -> result.append(node.path("attrs").path("text").asText());
      case "hardBreak" -> result.append('\n');
      default -> {
        for (var child : node.path("content")) append(child, result);
        if (List.of("paragraph", "heading", "codeBlock", "tableRow").contains(type))
          result.append('\n');
      }
    }
  }
}
