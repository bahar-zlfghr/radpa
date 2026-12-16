package ir.riton.radpa.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.integration.jira.JiraHistory;
import ir.riton.radpa.integration.jira.JiraQuestions;
import ir.riton.radpa.ai.OpenAiPreparedClient.RelatedIssue;
import ir.riton.radpa.ai.OpenAiPreparedClient.SimilarityDecision;
import ir.riton.radpa.ai.OpenAiPreparedClient.ReviewContext;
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

  @Test
  void draftUsesHistoricalSignalsAndTheQuestionField() throws Exception {
    var enabled = spy(new OpenAiPreparedClient(json, "test-key", "test-model", true));
    var context = new JiraHistory.Context(List.of(JiraHistory.Topic.SAVE),
        List.of(new JiraHistory.Signal(JiraQuestions.STEP, 3)), 4, true);
    String draft = "مشکل ذخیره‌سازی در کدام مرحله دیده می‌شود؟";
    doAnswer(call -> {
      var request = json.valueToTree(call.getArgument(0, Map.class));
      var input = json.readTree(request.path("input").asText());
      assertThat(input.at("/questions/0/question").asText()).isEqualTo("STEP");
      assertThat(input.at("/questions/0/examples").asInt()).isEqualTo(3);
      assertThat(input.at("/formal").asBoolean()).isTrue();
      assertThat(request.at("/text/format/schema/required").toString()).isEqualTo("[\"question\",\"text\"]");
      assertThat(request.path("instructions").asText())
          .contains("\"questions\"", "\"examples\"", "{\"question\":\"ABSTAIN\",\"text\":\"\"}");
      return response("STEP", draft);
    }).when(enabled).send(anyMap());

    assertThat(enabled.draftJiraReply(context).reply().text()).isEqualTo(draft);
    assertThat(client.parseJiraReply(response("ABSTAIN", ""), List.of("STEP", "ABSTAIN")).retryable()).isFalse();
  }

  @Test
  void reviewUsesSuppliedIssuesAndKeepsSchemaCompatibleMatches() throws Exception {
    var enabled = spy(new OpenAiPreparedClient(json, "test-key", "test-model", true));
    var current = new ReviewContext("QA-1", "Saving fails", "Invoice save fails", List.of("Fails after approval"));
    var candidate = new ReviewContext("QA-2", "Invoice save", "Saving fails after approval", List.of());
    var match = new RelatedIssue("QA-2", "خطا بعد از تأیید فاکتور رخ می‌دهد.", "", "Saving fails after approval", "Fails after approval", SimilarityDecision.SIMILAR);
    doAnswer(call -> {
      var request = json.valueToTree(call.getArgument(0, Map.class));
      var input = json.readTree(request.path("input").asText());
      assertThat(input.at("/current/comments/0").asText()).isEqualTo("Fails after approval");
      assertThat(input.at("/candidates/0/key").asText()).isEqualTo("QA-2");
      assertThat(request.at("/text/format/schema/required").toString())
          .isEqualTo("[\"summary\",\"followUp\",\"assessments\"]");
      assertThat(request.at("/text/format/schema/properties/assessments/items/required").toString())
          .isEqualTo("[\"key\",\"decision\",\"reason\",\"resolution\",\"sourceQuote\",\"currentQuote\"]");
      assertThat(request.path("instructions").asText()).contains("assessments", "Set \"resolution\" to an empty string")
          .doesNotContain("similarTickets");
      return modelResponse(Map.of("summary", "ذخیرهٔ فاکتور پس از تأیید خطا می‌دهد.", "followUp", "",
          "assessments", List.of(new RelatedIssue("QA-9", "خارج از فهرست", ""), match, match)));
    }).when(enabled).send(anyMap());

    var result = enabled.reviewJiraTicket(current, List.of(candidate));
    assertThat(result.followUp()).isEmpty();
    assertThat(result.similar()).containsExactly(match);
  }

  @Test
  void reviewRedactsLowercaseEmailsAndCredentialsBeforeSendingContext() throws Exception {
    var enabled=spy(new OpenAiPreparedClient(json,"test-key","test-model",true));
    doAnswer(call->{
      var request=json.valueToTree(call.getArgument(0,Map.class));
      String input=request.path("input").asText();
      assertThat(input).doesNotContain("person@example.test","sensitive-value");
      assertThat(input).contains("REDACTED");
      return modelResponse(Map.of("summary","خلاصه","followUp","","assessments",List.of()));
    }).when(enabled).send(anyMap());
    enabled.reviewJiraTicket(new ReviewContext("QA-1","contact person@example.test","token=sensitive-value",List.of()),List.of());
  }

  @Test
  void confirmedMatchSurvivesInvalidExcerptsWithoutPublishingInventedQuotesOrFixes() throws Exception {
    var enabled = spy(new OpenAiPreparedClient(json, "test-key", "test-model", true));
    var current = new ReviewContext("QA-1", "Invoice save timeout", "After approval saving fails", List.of());
    var candidate = new ReviewContext("QA-2", "Invoice save timeout", "Saving fails after approval", List.of());
    doAnswer(call -> {
      var request = json.valueToTree(call.getArgument(0, Map.class));
      assertThat(request.path("instructions").asText()).contains("CURRENT issue", "contradictory",
          "NO minimum excerpt length", "without discarding", "Abstain", "matching fix alone", "redaction placeholders");
      return modelResponse(Map.of("summary", "خلاصه", "followUp", "", "assessments", List.of(
          new RelatedIssue("QA-2", "رفتار مشترک در ذخیره پس از تأیید", "Invented applied fix",
              "Paraphrased candidate evidence", "Paraphrased current evidence", SimilarityDecision.SIMILAR))));
    }).when(enabled).send(anyMap());
    assertThat(enabled.reviewJiraTicket(current, List.of(candidate)).similar()).singleElement().satisfies(match -> {
      assertThat(match.sourceQuote()).isEmpty();
      assertThat(match.currentQuote()).isEmpty();
      assertThat(match.resolution()).isEmpty();
    });
  }

  @Test
  void doesNotAcceptRedactionPlaceholdersAsTechnicalEvidence() throws Exception {
    var enabled = spy(new OpenAiPreparedClient(json, "test-key", "test-model", true));
    var current = new ReviewContext("QA-1", "Invoice save timeout", "token=sensitive-value", List.of());
    var candidate = new ReviewContext("QA-2", "Invoice save timeout", "token=sensitive-value", List.of());
    doAnswer(call -> modelResponse(Map.of("summary", "خلاصه", "followUp", "", "assessments", List.of(
        new RelatedIssue("QA-2", "اطلاعات پوشانده‌شده", "", "token=[REDACTED]", "token=[REDACTED]", SimilarityDecision.SIMILAR)))))
        .when(enabled).send(anyMap());
    assertThat(enabled.reviewJiraTicket(current, List.of(candidate)).similar()).singleElement().satisfies(match -> {
      assertThat(match.sourceQuote()).isEmpty();
      assertThat(match.currentQuote()).isEmpty();
    });
  }

  @Test
  void onlyExplicitSimilarDecisionsSurviveEvenWhenRejectedCandidatesHaveValidQuotes() throws Exception {
    var enabled = spy(new OpenAiPreparedClient(json, "test-key", "test-model", true));
    var current = new ReviewContext("QA-1", "Invoice save timeout", "After approval saving fails", List.of());
    var candidates = List.of("QA-2", "QA-3", "QA-4", "QA-5").stream().map(key ->
        new ReviewContext(key, "Invoice save timeout", "Saving fails after approval", List.of())).toList();
    var accepted = new RelatedIssue("QA-2", "رفتار مشترک در ذخیره پس از تأیید", "",
        "Saving fails after approval", "After approval saving fails", SimilarityDecision.SIMILAR);
    doAnswer(call -> {
      var request = json.valueToTree(call.getArgument(0, Map.class));
      assertThat(request.at("/text/format/schema/properties/assessments/items/properties/decision/enum"))
          .isEqualTo(json.valueToTree(List.of("SIMILAR", "NOT_SIMILAR", "INSUFFICIENT_EVIDENCE")));
      return modelResponse(Map.of("summary", "خلاصه", "followUp", "", "assessments", List.of(
          accepted,
          new RelatedIssue("QA-3", "مشابه نیست؛ عملیات متفاوت است", "",
              "Saving fails after approval", "After approval saving fails", SimilarityDecision.NOT_SIMILAR),
          new RelatedIssue("QA-4", "شباهت قابل تأیید نیست", "",
              "Saving fails after approval", "After approval saving fails", SimilarityDecision.INSUFFICIENT_EVIDENCE),
          new RelatedIssue("QA-5", "بدون تصمیم صریح", "",
              "Saving fails after approval", "After approval saving fails"))));
    }).when(enabled).send(anyMap());
    assertThat(enabled.reviewJiraTicket(current, candidates).similar()).containsExactly(accepted);
  }

  @Test
  void rejectedUncertainAndMissingDecisionsProduceAnEmptySimilarList() throws Exception {
    var enabled = spy(new OpenAiPreparedClient(json, "test-key", "test-model", true));
    var context = new ReviewContext("QA-1", "Invoice save timeout", "After approval saving fails", List.of());
    var candidate = new ReviewContext("QA-2", "Invoice save timeout", "Saving fails after approval", List.of());
    for (var decision : java.util.Arrays.asList(SimilarityDecision.NOT_SIMILAR, SimilarityDecision.INSUFFICIENT_EVIDENCE, null)) {
      var assessment = json.valueToTree(new RelatedIssue("QA-2", "مشابه تأیید نشد", "",
          "Saving fails after approval", "After approval saving fails", decision));
      if (decision == null) ((com.fasterxml.jackson.databind.node.ObjectNode) assessment).remove("decision");
      doAnswer(call -> modelResponse(Map.of("summary", "خلاصه", "followUp", "", "assessments", List.of(assessment))))
          .when(enabled).send(anyMap());
      var result = enabled.reviewJiraTicket(context, List.of(candidate));
      assertThat(result).isNotNull();
      assertThat(result.similar()).isEmpty();
    }
  }

  @Test
  void conflictingDuplicateDecisionsCannotTurnARejectedCandidateIntoAMatch() throws Exception {
    var enabled = spy(new OpenAiPreparedClient(json, "test-key", "test-model", true));
    var context = new ReviewContext("QA-1", "Invoice save timeout", "After approval saving fails", List.of());
    var candidate = new ReviewContext("QA-2", "Invoice save timeout", "Saving fails after approval", List.of());
    for (boolean rejectionFirst : List.of(true, false)) {
      var positive = new RelatedIssue("QA-2", "تأیید", "", "Saving fails after approval",
          "After approval saving fails", SimilarityDecision.SIMILAR);
      var negative = new RelatedIssue("QA-2", "مشابه نیست", "", "", "", SimilarityDecision.NOT_SIMILAR);
      doAnswer(call -> modelResponse(Map.of("summary", "خلاصه", "followUp", "", "assessments",
          rejectionFirst ? List.of(negative, positive) : List.of(positive, negative))))
          .when(enabled).send(anyMap());
      assertThat(enabled.reviewJiraTicket(context, List.of(candidate)).similar()).isEmpty();
    }
  }

  @Test
  void unknownDecisionOrLegacySimilarArrayFailsClosed() throws Exception {
    var enabled = spy(new OpenAiPreparedClient(json, "test-key", "test-model", true));
    var context = new ReviewContext("QA-1", "Invoice save timeout", "After approval saving fails", List.of());
    var candidate = new ReviewContext("QA-2", "Invoice save timeout", "Saving fails after approval", List.of());
    var legacy = Map.of("key", "QA-2", "reason", "مشابه نیست", "resolution", "",
        "sourceQuote", "Saving fails after approval", "currentQuote", "After approval saving fails");
    var unknown = new java.util.HashMap<String, Object>(legacy);
    unknown.put("decision", "MAYBE");
    doAnswer(call -> modelResponse(Map.of("summary", "خلاصه", "followUp", "", "assessments", List.of(unknown))))
        .when(enabled).send(anyMap());
    assertThat(enabled.reviewJiraTicket(context, List.of(candidate))).isNull();
    doAnswer(call -> modelResponse(Map.of("summary", "خلاصه", "followUp", "", "similar", List.of(legacy))))
        .when(enabled).send(anyMap());
    assertThat(enabled.reviewJiraTicket(context, List.of(candidate))).isNull();
  }

  @Test
  void acceptsConfirmedMatchesWithEmptyNullShortOrUnverifiableExcerpts() throws Exception {
    var enabled = spy(new OpenAiPreparedClient(json, "test-key", "test-model", true));
    var current = new ReviewContext("QA-1", "Invoice save timeout", "After approval saving fails", List.of());
    var candidate = new ReviewContext("QA-2", "Invoice save timeout", "Saving fails after approval", List.of());
    for (String quote : java.util.Arrays.asList("", null, "timeout", "Paraphrased wording", "x".repeat(1501))) {
      doAnswer(call -> modelResponse(Map.of("summary", "خلاصه", "followUp", "", "assessments", List.of(
          new RelatedIssue("QA-2", "عملیات ذخیره و رفتار یکسان", null, quote, quote, SimilarityDecision.SIMILAR)))))
          .when(enabled).send(anyMap());
      assertThat(enabled.reviewJiraTicket(current, List.of(candidate)).similar()).singleElement().satisfies(match -> {
        assertThat(match.sourceQuote()).isEqualTo("timeout".equals(quote) ? "timeout" : "");
        assertThat(match.currentQuote()).isEqualTo("timeout".equals(quote) ? "timeout" : "");
        assertThat(match.resolution()).isEmpty();
      });
    }
  }

  private JsonNode response(String question, String text) throws Exception {
    return modelResponse(Map.of("question", question, "text", text));
  }

  private JsonNode modelResponse(Map<String, ?> fields) throws Exception {
    return json.valueToTree(Map.of("status", "completed", "output", List.of(Map.of("content", List.of(
        Map.of("type", "output_text", "text", json.writeValueAsString(fields)))))));
  }
}
