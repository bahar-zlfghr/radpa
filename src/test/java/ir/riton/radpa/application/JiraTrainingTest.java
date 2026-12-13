package ir.riton.radpa.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.Ticket;
import ir.riton.radpa.domain.TrainingSuggestionState;
import ir.riton.radpa.integration.jira.*;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.integration.jira.JiraReader.Summary;
import ir.riton.radpa.persistence.TicketRepository;
import java.net.URI;
import java.nio.file.Path;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JiraTrainingTest {
  static final String QUOTE =
      "برای استفاده از ثبت اطلاعات پرونده، آموزش کاربری توسط پشتیبان ارائه شد.";
  JiraTrainingRules rules;
  JiraAssistancePolicies policies;
  JiraTrainingSuggestions training;
  AtlassianJiraReader jira;
  JdbcTemplate db;
  Ticket local;

  @BeforeEach
  void setup(@TempDir Path temp) {
    var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("training.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    db = new JdbcTemplate(source);
    var json = new ObjectMapper();
    rules = new JiraTrainingRules(new ir.riton.radpa.persistence.TrainingRuleRepository(db, json));
    policies = new JiraAssistancePolicies(db, json);
    var tickets = mock(TicketRepository.class);
    jira = mock(AtlassianJiraReader.class);
    local = Ticket.create("SUP-1", "", "A", false, 0);
    local.jiraIssueId = "100";
    when(tickets.findByKey("SUP-1")).thenReturn(Optional.of(local));
    when(jira.readForIntake("SUP-1", true))
        .thenReturn(issue("SUP-1", "100", "روش ثبت اطلاعات پرونده"));
    when(jira.reviewIssue("OLD-1"))
        .thenReturn(
            new AtlassianJiraReader.ReviewIssue(issue("OLD-1", "99", QUOTE), List.of(QUOTE)));
    training =
        new JiraTrainingSuggestions(
            new ir.riton.radpa.persistence.TrainingSuggestionRepository(db),
            rules,
            policies,
            tickets,
            mock(RadpaService.class),
            new ir.riton.radpa.integration.delivery.HttpDeliveryExecutor());
  }

  @Test
  void evidenceSelectionReturnsOnlyAccessibleOriginalPassagesAndPreservesExactText() {
    when(jira.reviewIssue("OLD-1")).thenReturn(new AtlassianJiraReader.ReviewIssue(
        issue("OLD-1", "99", QUOTE), List.of(QUOTE, "[RADPA-TRAINING:test] generated")));
    var evidence = rules.evidence(jira, "OLD-1");
    assertThat(evidence.product()).isEqualTo("A");
    assertThat(evidence.passages()).extracting(JiraTrainingRules.Passage::text).contains(QUOTE);
    assertThat(evidence.passages()).noneMatch(p -> p.text().startsWith("[RADPA-"));
    assertThatThrownBy(() -> rules.evidence(jira, "invalid"))
        .isInstanceOf(IllegalArgumentException.class);
    when(jira.reviewIssue("DENIED-1")).thenThrow(new org.springframework.web.server.ResponseStatusException(
        org.springframework.http.HttpStatus.FORBIDDEN));
    assertThatThrownBy(() -> rules.evidence(jira, "DENIED-1"))
        .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
  }

  @Test
  void noRuleDoesNotGuessAndManualApprovalRecordsOnlyInternalByDefault() {
    assertThat(training.evaluate(jira, "analyst", "SUP-1")).isEmpty();
    verify(jira, never()).publishCustomerMessage(anyString(), anyString());
    assertThatThrownBy(
            () ->
                rules.approve(
                    jira,
                    "reviewer",
                    new JiraTrainingRules.Input(
                        "A",
                        List.of("ثبت اطلاعات", "پرونده"),
                        "OLD-1",
                        "این شاهد اختراعی و در سابقه موجود نیست.",
                        "راهنما")))
        .isNotNull();
    var rule =
        rules.approve(
            jira,
            "reviewer",
            new JiraTrainingRules.Input(
                "A",
                List.of("ثبت اطلاعات", "پرونده"),
                "OLD-1",
                QUOTE,
                "روش ثبت پرونده را مطابق راهنما مرور کنید."));
    var suggestion = training.evaluate(jira, "analyst", "SUP-1").getFirst();
    assertThat(suggestion.state()).isEqualTo(TrainingSuggestionState.NEW);
    verify(jira, never()).publishReviewNote(anyString(), anyString(), anyString());
    assertThat(training.approve(jira, "analyst", suggestion.id(), suggestion.bodyHash()).state())
        .isEqualTo(TrainingSuggestionState.RECORDED);
    verify(jira).publishReviewNote(eq("SUP-1"), contains("RADPA-TRAINING"), contains(QUOTE));
    verify(jira, never()).publishCustomerMessage(anyString(), anyString());
    rules.revoke(rule.id());
  }

  @Test
  void automaticPublicGuidanceIsOptInAndUnknownPostsNeverRepeat() {
    rules.approve(
        jira,
        "reviewer",
        new JiraTrainingRules.Input(
            "A",
            List.of("ثبت اطلاعات", "پرونده"),
            "OLD-1",
            QUOTE,
            "راهنمای تأییدشده را مرور کنید."));
    var p = policies.get("analyst");
    policies.save(
        "analyst",
        new JiraAssistancePolicies.Policy(
            p.improvementMode(),
            JiraAssistancePolicies.Mode.AUTOMATIC,
            p.improvementProject(),
            p.improvementType(),
            p.minimumOccurrences(),
            p.windowDays(),
            p.similarity(),
            p.trainingTemplate(),
            true));
    // false means the remote outcome was not confirmed, not a permission to resend.
    when(jira.publishCustomerMessage(anyString(), anyString())).thenReturn(false);
    assertThat(training.evaluate(jira, "analyst", "SUP-1").getFirst().state())
        .isEqualTo(TrainingSuggestionState.POSTING);
    training.evaluate(jira, "analyst", "SUP-1");
    verify(jira, times(1)).publishCustomerMessage(anyString(), anyString());
  }

  @Test
  void conflictingApprovedRulesDoNotBecomeAnAutomaticEducationalVerdict() {
    rules.approve(
        jira,
        "reviewer",
        new JiraTrainingRules.Input(
            "A", List.of("ثبت اطلاعات", "پرونده"), "OLD-1", QUOTE, "راهنمای یک"));
    rules.approve(
        jira,
        "reviewer",
        new JiraTrainingRules.Input(
            "A", List.of("ثبت اطلاعات", "پرونده"), "OLD-1", QUOTE, "راهنمای متفاوت"));
    assertThatThrownBy(() -> training.evaluate(jira, "analyst", "SUP-1"))
        .hasMessageContaining("متعارض");
    verify(jira, never()).publishCustomerMessage(anyString(), anyString());
  }

  @Test
  void analystsHaveIndependentSuggestionsButShareOnePublicDelivery() {
    rules.approve(
        jira,
        "reviewer",
        new JiraTrainingRules.Input(
            "A", List.of("ثبت اطلاعات", "پرونده"), "OLD-1", QUOTE, "راهنما"));
    for (String user : List.of("first", "second")) {
      var p = policies.get(user);
      policies.save(
          user,
          new JiraAssistancePolicies.Policy(
              p.improvementMode(),
              JiraAssistancePolicies.Mode.MANUAL,
              p.improvementProject(),
              p.improvementType(),
              p.minimumOccurrences(),
              p.windowDays(),
              p.similarity(),
              p.trainingTemplate(),
              true));
    }
    var first = training.evaluate(jira, "first", "SUP-1").getFirst();
    var second = training.evaluate(jira, "second", "SUP-1").getFirst();
    assertThat(first.id()).isNotEqualTo(second.id());
    assertThatThrownBy(() -> training.approve(jira, "second", first.id(), first.bodyHash()))
        .isNotNull();
    when(jira.publishCustomerMessage(anyString(), anyString())).thenReturn(false);
    assertThat(training.approve(jira, "first", first.id(), first.bodyHash()).state())
        .isEqualTo(TrainingSuggestionState.POSTING);
    assertThat(training.approve(jira, "second", second.id(), second.bodyHash()).state())
        .isEqualTo(TrainingSuggestionState.POSTING);
    verify(jira, times(1)).publishCustomerMessage(anyString(), anyString());
    db.update("UPDATE jira_training_delivery SET updated_at=0");
    when(jira.publicCommentBody("SUP-1", "comment-1")).thenReturn(first.body());
    assertThat(training.reconcile(jira, "second", second.id(), "comment-1").state())
        .isEqualTo(TrainingSuggestionState.SENT);
    assertThat(training.reconcile(jira, "first", first.id(), "comment-1").state())
        .isEqualTo(TrainingSuggestionState.SENT);
    verify(jira, times(1)).publishCustomerMessage(anyString(), anyString());
  }

  @Test
  void upgradePreservesUnknownLegacyDeliveryAndOriginalOwner(@TempDir Path temp) {
    var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("legacy.sqlite"));
    Flyway.configure()
        .dataSource(source)
        .locations("classpath:db/sqlite")
        .target("18")
        .load()
        .migrate();
    var legacy = new JdbcTemplate(source);
    legacy.update(
        "INSERT INTO"
            + " jira_training_suggestions(id,username,issue_id,issue_key,rule_id,content_hash,body,body_hash,state,updated_at)"
            + " VALUES ('old','first','100','SUP-1','rule','hash','body','bodyhash','POSTING',7)");
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    assertThat(
            legacy.queryForObject(
                "SELECT state FROM jira_training_delivery WHERE issue_id='100' AND rule_id='rule'",
                String.class))
        .isEqualTo("POSTING");
    assertThat(
            legacy.queryForObject(
                "SELECT username FROM jira_training_suggestions WHERE id='old'", String.class))
        .isEqualTo("first");
  }

  static IntakeIssue issue(String key, String id, String text) {
    var url = URI.create("https://jira.example.test/browse/" + key);
    return new IntakeIssue(
        id,
        new Summary(
            key, text, "Open", "A", "Medium", "Support", "SUP", "Customer", List.of(), url, false),
        text,
        "1",
        false,
        List.of(),
        url,
        "service_desk");
  }
}
