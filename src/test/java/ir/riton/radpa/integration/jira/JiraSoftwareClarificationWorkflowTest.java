package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.*;

import ir.riton.radpa.application.*;
import ir.riton.radpa.persistence.TicketRepository;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Real Software HTTP adapter, actual knowledge workflow and durable message receipts. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:sqlite::memory:",
    "radpa.jira.auth-mode=none", "radpa.jira.jql=project = TEST",
    "radpa.jira.intake-enabled=false", "radpa.jira.automation-enabled=true",
    "radpa.jira.webhook-enabled=true",
    "radpa.jira.webhook-secret=isolated-software-fixture-secret-at-least-32",
    "radpa.jira.webhook-delay-ms=3600000",
    "radpa.jira.automation-username=publisher", "radpa.jira.support-status=Support",
    "radpa.auth.jira-publisher.password=fixture-password",
    "radpa.jira.review.acknowledgement-status=Review",
    "radpa.jira.review.clarification-status=Waiting",
    "radpa.scheduler-delay-ms=3600000"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class JiraSoftwareClarificationWorkflowTest {
  static final SoftwareJiraFixture FIXTURE = fixture();
  @Autowired AtlassianJiraReader jira;
  @Autowired RadpaService service;
  @Autowired JiraAutomation automation;
  @Autowired JiraCustomerMessages messages;
  @Autowired TicketRepository tickets;
  @Autowired TicketDeadlines deadlines;
  @Autowired JiraHandoverDelivery handovers;
  @Autowired JdbcTemplate db;

  static SoftwareJiraFixture fixture() {
    try {return new SoftwareJiraFixture(3);}
    catch (Exception e) {throw new IllegalStateException(e);}
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("radpa.jira.base-url", FIXTURE::baseUrl);
  }

  @BeforeEach
  void setup() {
    FIXTURE.comments.clear(); FIXTURE.requests.clear(); FIXTURE.postCount.set(0);
    FIXTURE.status = "Open";
    FIXTURE.sender = "customer"; // A single-account demo must not mistake Radpa messages for replies.
    messages.savePreferences("publisher", new JiraCustomerMessages.Preferences(
        new JiraCustomerMessages.Policy(JiraCustomerMessages.Mode.AUTOMATIC, "در دست بررسی است."),
        new JiraCustomerMessages.Policy(JiraCustomerMessages.Mode.AUTOMATIC, "برای ادامه: {question}")));
    assertThat(automation.enabled()).isTrue();
  }

  @AfterAll static void stop() {FIXTURE.close();}

  void receive() {
    var issue = jira.readForIntake("TEST-1", true);
    service.receiveJira(issue, false);
    automation.onIntake(jira, issue);
  }

  @Test
  void incompleteTicketGetsAckThenClarificationPartialReplyResetsDeadlineAndHumanStartStopsWrites() {
    receive();
    var waiting = tickets.findByJiraIssueId("777").orElseThrow();
    assertThat(waiting.phase).isEqualTo("waiting");
    assertThat(waiting.missing).containsExactlyInAnyOrder("username", "step");
    assertThat(FIXTURE.postCount).hasValue(2);
    assertThat(JiraRichText.text(FIXTURE.comments.getFirst().path("body"))).isEqualTo("در دست بررسی است.");
    assertThat(JiraRichText.text(FIXTURE.comments.get(1).path("body"))).contains("شناسه کاربری", "مرحله");
    assertThat(FIXTURE.status).isEqualTo("Waiting");
    var receipt = messages.latestClarification("777");
    assertThat(waiting.deadline).isEqualTo(receipt.postedAt() + 30 * 60_000L);
    Long firstDeadline = waiting.deadline;
    assertThat(JiraContent.fingerprint(jira.reviewIssue("TEST-1").issue()))
        .isEqualTo(waiting.jiraContentHash);
    receive();
    assertThat(FIXTURE.postCount).hasValue(2);
    assertThat(tickets.findByJiraIssueId("777").orElseThrow().deadline).isEqualTo(firstDeadline);

    FIXTURE.reply("نام کاربری: customer-1", "customer", false);
    receive();
    var partial = tickets.findByJiraIssueId("777").orElseThrow();
    assertThat(partial.missing).containsExactly("step");
    assertThat(FIXTURE.postCount).hasValue(3);
    assertThat(JiraRichText.text(FIXTURE.comments.getLast().path("body")))
        .contains("مرحله").doesNotContain("شناسه کاربری");
    assertThat(partial.deadline).isGreaterThan(firstDeadline);
    assertThat(partial.deadline).isEqualTo(messages.latestClarification("777").postedAt() + 30 * 60_000L);

    FIXTURE.reply("مرحله بروز مشکل: ثبت پیش‌نویس", "customer", false);
    receive();
    var ready = tickets.findByJiraIssueId("777").orElseThrow();
    assertThat(ready.phase).isEqualTo("ready");
    assertThat(ready.deadline).isNull();
    assertThat(FIXTURE.postCount).hasValue(3);

    service.command(ready.id, ready.version, "start", null, null, null, null,
        List.of(), "support", null, "publisher");
    FIXTURE.reply("توضیح تازه پس از شروع انسانی", "customer", false);
    receive();
    assertThat(tickets.findByJiraIssueId("777").orElseThrow().phase).isEqualTo("handling");
    assertThat(FIXTURE.postCount).hasValue(3);
    assertThatThrownBy(() -> jira.publishCustomerMessage("TEST-1", "نباید ارسال شود"))
        .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    assertThat(FIXTURE.requests).noneMatch(p -> p.contains("servicedeskapi"));
  }

  @Test
  void expiredSoftwareTicketHandsOverWithRestrictedMissingItemsNote() {
    receive();
    db.update("UPDATE tickets SET deadline=1 WHERE jira_issue_id='777'");
    assertThat(deadlines.expireDue()).isEqualTo(1);
    handovers.deliver();
    assertThat(FIXTURE.status).isEqualTo("Support");
    assertThat(FIXTURE.postCount).hasValue(3);
    var note = FIXTURE.comments.getLast();
    assertThat(note.at("/visibility/type").asText()).isEqualTo("role");
    assertThat(note.at("/visibility/value").asText()).isEqualTo("Administrator");
    assertThat(JiraRichText.text(note.path("body"))).contains("نواقص باقی‌مانده", "شناسه کاربری", "مرحله");
    handovers.deliver();
    assertThat(FIXTURE.postCount).hasValue(3);
    assertThat(db.queryForObject("SELECT state FROM jira_handover_outbox WHERE issue_id='777'", String.class))
        .isEqualTo("COMPLETE");
  }
}
