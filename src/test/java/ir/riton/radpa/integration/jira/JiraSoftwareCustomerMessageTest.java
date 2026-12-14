package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.*;

import ir.riton.radpa.application.*;
import java.nio.file.Path;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;

class JiraSoftwareCustomerMessageTest {
  @ParameterizedTest
  @ValueSource(ints = {2, 3})
  void platformCommentsPreservePersianLinesAndOnlyAcceptUnrestrictedReporterReplies(int version)
      throws Exception {
    try (var fixture = new SoftwareJiraFixture(version)) {
      var reader = fixture.reader();
      String body = "با سلام و احترام\n\nلطفاً مرحلهٔ بروز خطا را اعلام کنید.\nبا سپاس";
      assertThat(reader.publishCustomerMessage("TEST-1", body)).isTrue();
      var posted = fixture.comments.getFirst();
      assertThat(posted.has("public")).isFalse();
      assertThat(posted.has("visibility")).isFalse();
      assertThat(posted.path("body").isTextual()).isEqualTo(version == 2);
      assertThat(reader.publicCommentBody("TEST-1", posted.path("id").asText())).isEqualTo(body);
      fixture.reply("نام کاربری: customer-1", "customer", false);
      fixture.reply("مرحله بروز مشکل: restricted", "customer", true);
      fixture.reply("مرحله بروز مشکل: other", "other", false);
      var review = reader.reviewIssue("TEST-1").issue();
      var intake = reader.readForIntake("TEST-1", true);
      assertThat(review.replies()).extracting(JiraIntakeReader.CustomerReply::body)
          .containsExactly("نام کاربری: customer-1");
      assertThat(intake.replies()).isEqualTo(review.replies());
      var restricted = fixture.comments.get(2);
      assertThatThrownBy(() -> reader.publicCommentBody("TEST-1", restricted.path("id").asText()))
          .isInstanceOf(ResponseStatusException.class);
      assertThat(fixture.requests).noneMatch(p -> p.contains("servicedeskapi"));
    }
  }

  @ParameterizedTest
  @ValueSource(ints = {2, 3})
  void sameAccountBotMessagesAreNotCustomerRepliesButRealCommentsStillAre(int version) throws Exception {
    try (var fixture = new SoftwareJiraFixture(version)) {
      fixture.sender = "customer";
      var reader = fixture.reader();
      String question = "لطفاً مرحلهٔ بروز مشکل را اعلام کنید.";
      reader.publishCustomerMessage("TEST-1", question);
      assertThat(reader.reviewIssue("TEST-1").issue().replies()).isEmpty();
      assertThat(reader.readForIntake("TEST-1", true).replies()).isEmpty();
      fixture.reply("مرحله بروز مشکل: ثبت پرونده", "customer", false);
      assertThat(reader.reviewIssue("TEST-1").issue().replies())
          .extracting(JiraIntakeReader.CustomerReply::body).containsExactly("مرحله بروز مشکل: ثبت پرونده");
    }
  }

  @Test
  void internalNotesUseConfiguredRoleAndNeverReuseAnUnrestrictedMarker() throws Exception {
    try (var fixture = new SoftwareJiraFixture(3)) {
      var reader = fixture.reader();
      reader.setSoftwareCommentRole("Support");
      fixture.reply("[RADPA-TEST]\npublic marker is not an internal receipt", "customer", false);
      reader.publishReviewNote("TEST-1", "[RADPA-TEST]", "نواقص باقی‌مانده: مرحله بروز مشکل");
      reader.publishReviewNote("TEST-1", "[RADPA-TEST]", "نباید دوباره ثبت شود");
      assertThat(fixture.postCount).hasValue(1);
      assertThat(fixture.comments.getLast().at("/visibility/value").asText()).isEqualTo("Support");
      reader.setSoftwareCommentRole("");
      assertThatThrownBy(() -> reader.publishReviewNote("TEST-1", "[OTHER]", "private"))
          .isInstanceOf(ResponseStatusException.class);
      assertThat(fixture.postCount).hasValue(1);
      assertThat(fixture.requests).noneMatch(p -> p.contains("servicedeskapi"));
    }
  }

  @Test
  void transitionFailureRetriesOnlyTransitionAndAmbiguousPostsAreReconciled(@TempDir Path temp)
      throws Exception {
    try (var fixture = new SoftwareJiraFixture(3)) {
      var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("messages.sqlite"));
      Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
      var db = new JdbcTemplate(source);
      var messages = new JiraCustomerMessages(db, "Review", "Waiting");
      var reader = fixture.reader();
      var reference = new RadpaService.JiraReference("TEST-1", "777");
      var analysis = new JiraTicketReview.Analysis(reader.reviewIssue("TEST-1").issue(), "", "", List.of(), "r");
      var draft = messages.draft("analyst", analysis);
      fixture.failTransition.set(true);
      assertThat(messages.send(reader, "TEST-1", draft, false, draft.body()).status())
          .isEqualTo(JiraCustomerMessages.Status.SENT);
      assertThat(messages.retryTransition(reader, reference).status())
          .isEqualTo(JiraCustomerMessages.Status.COMPLETE);
      assertThat(fixture.postCount).hasValue(1);
      analysis = new JiraTicketReview.Analysis(reader.reviewIssue("TEST-1").issue(), "", "مرحله را اعلام کنید.",
          List.of(), "r", false, JiraTicketReview.Readiness.INCOMPLETE);
      var clarification = messages.draft("analyst", analysis);
      fixture.ambiguousPost.set(true);
      assertThat(messages.send(reader, "TEST-1", clarification, false, clarification.body()).status())
          .isEqualTo(JiraCustomerMessages.Status.POSTING);
      messages.send(reader, "TEST-1", clarification, false, clarification.body());
      assertThat(fixture.postCount).hasValue(2);
      db.update("UPDATE jira_customer_message_delivery SET updated_at=0 WHERE status='POSTING'");
      var id = fixture.comments.getLast().path("id").asText();
      assertThat(messages.reconcile(reader, reference, "analyst", id, false).status())
          .isEqualTo(JiraCustomerMessages.Status.SENT);
      assertThat(messages.retryTransition(reader, reference).status())
          .isEqualTo(JiraCustomerMessages.Status.COMPLETE);
      assertThat(fixture.postCount).hasValue(2);
    }
  }

  @Test
  void closedHumanOwnedAndUnsupportedProjectsCannotSend() throws Exception {
    try (var fixture = new SoftwareJiraFixture(3)) {
      var reader = fixture.reader();
      fixture.status = "Closed";
      assertThatThrownBy(() -> reader.publishCustomerMessage("TEST-1", "no"))
          .isInstanceOf(ResponseStatusException.class);
      fixture.status = "Open";
      reader.setWriteGuard(new JiraWriteGuard(null, "Open"));
      assertThatThrownBy(() -> reader.publishCustomerMessage("TEST-1", "no"))
          .isInstanceOf(ResponseStatusException.class);
      reader.setWriteGuard(new JiraWriteGuard(null, ""));
      fixture.projectType = "business";
      assertThatThrownBy(() -> reader.publishCustomerMessage("TEST-1", "no"))
          .isInstanceOf(ResponseStatusException.class);
      fixture.projectType = "software";
      fixture.status = "Closed";
      fixture.reply("[RADPA-CLOSURE:test]\nnot a JSM closure receipt", "customer", true);
      reader.setSoftwareCommentRole("Support");
      assertThatThrownBy(() -> reader.publishClosureNote("TEST-1", "777", "[RADPA-CLOSURE:test]", "no"))
          .isInstanceOf(ResponseStatusException.class);
      assertThat(fixture.postCount).hasValue(0);
    }
  }
}
