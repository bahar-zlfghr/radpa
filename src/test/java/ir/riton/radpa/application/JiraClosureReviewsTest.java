package ir.riton.radpa.application;

import static ir.riton.radpa.domain.ClosureReviewState.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.*;
import ir.riton.radpa.domain.JiraClosureReview.*;
import ir.riton.radpa.integration.jira.*;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.persistence.KnowledgeRepository;
import java.nio.file.Path;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JiraClosureReviewsTest {
  JiraClosureReviews reviews;
  KnowledgeRepository knowledge;
  Ticket local;

  @BeforeEach
  void setup(@TempDir Path temp) {
    var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("closure.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    knowledge = mock(KnowledgeRepository.class);
    reviews =
        new JiraClosureReviews(
            new ir.riton.radpa.persistence.JiraClosureReviewRepository(
                new JdbcTemplate(source), new ObjectMapper()),
            knowledge,
            new ir.riton.radpa.integration.delivery.HttpDeliveryExecutor());
    local = Ticket.create("SUP-1", "", "A", false, 0);
    local.jiraIssueId = "100";
    local.handledBy = "analyst";
  }

  @Test
  void replaysDoNotDuplicateAndReopeningPreservesDraftAndCreatesANewCycle() {
    reviews.observe(issue(false), local);
    reviews.observe(issue(true), local);
    reviews.observe(issue(true), local);
    var first = reviews.list("analyst").getFirst();
    assertThat(first.cycle()).isEqualTo(1);
    var draft = new Answers(Map.of(), "شرح ناقص", "", "");
    var saved = reviews.draft("analyst", first.id(), first.version(), draft);
    assertThat(reviews.get("analyst", first.id()).answers()).isEqualTo(draft);
    assertThatThrownBy(() -> reviews.draft("analyst", first.id(), first.version(), draft))
        .isNotNull();
    reviews.observe(issue(false), local);
    assertThat(reviews.pending("analyst")).isEmpty();
    assertThat(reviews.get("analyst", first.id()).state()).isEqualTo(REOPENED);
    assertThat(reviews.get("analyst", first.id()).answers()).isEqualTo(draft);
    reviews.observe(issue(true), local);
    assertThat(reviews.list("analyst")).hasSize(2);
    assertThat(reviews.list("analyst").stream().anyMatch(r -> r.cycle() == 2)).isTrue();
    assertThatThrownBy(() -> reviews.get("other", saved.id())).isNotNull();
  }

  @Test
  void finalSubmissionRequiresChecksButNeverInventsAnUnknownCause() {
    reviews.observe(issue(false), local);
    reviews.observe(issue(true), local);
    var r = reviews.list("analyst").getFirst();
    assertThatThrownBy(
            () ->
                reviews.submit(
                    "analyst",
                    r.id(),
                    r.version(),
                    new Answers(Map.of(), "مسئله ثبت پرونده", "", "اقدام ثبت‌شده"),
                    issue(true)))
        .isNotNull();
    var checks = new HashMap<String, Boolean>();
    r.items().forEach(i -> checks.put(i.id(), true));
    var answer =
        new Answers(checks, "مسئله ثبت اطلاعات پرونده", "", "آموزش استفاده از فرم ارائه شد.");
    var submitted = reviews.submit("analyst", r.id(), r.version(), answer, issue(true));
    assertThat(submitted.state()).isEqualTo(SUBMITTED);
    var captured = ArgumentCaptor.forClass(Knowledge.class);
    verify(knowledge).save(captured.capture());
    assertThat(captured.getValue().cause).isEmpty();
    assertThat(captured.getValue().verified).isFalse();
    assertThat(captured.getValue().solution).isEqualTo(answer.solution());
    var jira = mock(AtlassianJiraReader.class);
    assertThat(reviews.publish(jira, "analyst", r.id()).state()).isEqualTo(PUBLISHED);
    reviews.publish(jira, "analyst", r.id());
    verify(jira, times(1))
        .publishClosureNote(eq("SUP-1"), eq("100"), anyString(), contains("ثبت نشده"));
  }

  @Test
  void ambiguousInternalPublicationIsReconciledWithoutAnotherPost() {
    reviews.observe(issue(false), local);
    reviews.observe(issue(true), local);
    var r = reviews.list("analyst").getFirst();
    var checks = new HashMap<String, Boolean>();
    r.items().forEach(i -> checks.put(i.id(), true));
    reviews.submit(
        "analyst",
        r.id(),
        r.version(),
        new Answers(checks, "مسئله ثبت اطلاعات پرونده", "", "اقدام انجام شد"),
        issue(true));
    var jira = mock(AtlassianJiraReader.class);
    doThrow(new org.springframework.web.client.RestClientException("unknown"))
        .when(jira)
        .publishClosureNote(anyString(), anyString(), anyString(), anyString());
    assertThatThrownBy(() -> reviews.publish(jira, "analyst", r.id())).isNotNull();
    assertThat(reviews.get("analyst", r.id()).state()).isEqualTo(PUBLISHING);
    assertThatThrownBy(() -> reviews.publish(jira, "analyst", r.id())).isNotNull();
    when(jira.hasInternalNote(anyString(), anyString())).thenReturn(true);
    assertThat(reviews.publish(jira, "analyst", r.id()).state()).isEqualTo(PUBLISHED);
    verify(jira, times(1)).publishClosureNote(anyString(), anyString(), anyString(), anyString());
  }

  @Test
  void initialClosedHistoryDoesNotFloodTheAnalystAndTemplatesAreVersioned() {
    reviews.observe(issue(true), local);
    assertThat(reviews.list("analyst")).isEmpty();
    var original = reviews.template();
    var next =
        reviews.saveTemplate(
            "reviewer",
            original.version(),
            List.of(new Item("result", "نتیجه ثبت شده است.", true)));
    reviews.observe(issue(false), local);
    reviews.observe(issue(true), local);
    var r = reviews.list("analyst").getFirst();
    assertThat(r.templateVersion()).isEqualTo(next.version());
    reviews.saveTemplate("reviewer", next.version(), original.items());
    assertThat(reviews.get("analyst", r.id()).items()).hasSize(1);
  }

  @Test
  void oldDraftRemainsEditableBeyondTheFirstPageAndPendingNoticesStillFindIt() {
    reviews.observe(issue(false), local);
    reviews.observe(issue(true), local);
    var old = reviews.list("analyst").getFirst();
    var answer = new Answers(Map.of(), "پیش‌نویس قدیمی", "", "");
    reviews.draft("analyst", old.id(), old.version(), answer);
    for (int i = 0; i < 101; i++) {
      var source =
          JiraTrainingTest.issue("SUP-" + (i + 2), "other-" + i, "مسئله ثبت اطلاعات پرونده");
      reviews.observe(source, local);
      reviews.observe(
          new IntakeIssue(
              source.id(),
              source.summary(),
              source.description(),
              "99",
              true,
              List.of(),
              source.browseUrl(),
              "service_desk"),
          local);
    }
    assertThat(reviews.list("analyst")).hasSize(100);
    assertThat(reviews.list("analyst", 100)).hasSize(2);
    assertThat(reviews.get("analyst", old.id()).answers()).isEqualTo(answer);
    assertThatThrownBy(() -> reviews.get("other", old.id())).isNotNull();
    assertThatThrownBy(() -> reviews.list("analyst", -1))
        .isInstanceOf(IllegalArgumentException.class);
    var resumed = reviews.get("analyst", old.id());
    assertThat(resumed.state()).isEqualTo(DRAFT);
    assertThat(reviews.draft("analyst", old.id(), resumed.version(), answer).state())
        .isEqualTo(DRAFT);
    assertThat(reviews.pending("analyst", 100)).extracting(Review::id).contains(old.id());
    assertThat(reviews.pending("other")).isEmpty();
  }

  static IntakeIssue issue(boolean closed) {
    var open = JiraTrainingTest.issue("SUP-1", "100", "مسئله ثبت اطلاعات پرونده");
    return new IntakeIssue(
        open.id(),
        open.summary(),
        open.description(),
        closed ? "99" : "1",
        closed,
        List.of(),
        open.browseUrl(),
        "service_desk");
  }
}
