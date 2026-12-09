package ir.riton.radpa;

import static org.assertj.core.api.Assertions.*;

import ir.riton.radpa.domain.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class ExplicitFieldsTest {
  @Test
  void extractsOnlyLabelledValuesAndDoesNotGuess() {
    var t =
        Ticket.create(
            "خطا",
            "نام کاربری: demo-user\nنمونه رخداد: سند 123\nشناسه خطا: نامشخص",
            "صدور",
            false,
            0);
    new Workflow().analyze(t, List.of(), 30, 0);
    assertThat(t.fields)
        .containsEntry("username", "demo-user")
        .containsEntry("sample", "سند 123")
        .doesNotContainKey("errorId");
  }

  @Test
  void conflictingValuesAndUnlabelledMentionsAreNotExtracted() {
    var t =
        Ticket.create(
            "خطا",
            "نام کاربری: one\nنام کاربری: two\nکاربر مسئول حسابداری گفت خطا رخ داده است",
            "صدور",
            false,
            0);
    ExplicitFields.extract(t);
    assertThat(t.fields).isEmpty();
  }

  @Test
  void humanOwnershipPreventsAutomaticFieldMutation() {
    var t = Ticket.create("خطا", "نام کاربری: demo-user", "صدور", false, 0);
    t.humanStarted = true;
    t.phase = "handling";
    new Workflow().analyze(t, List.of(), 30, 0);
    assertThat(t.fields).isEmpty();
  }

  @Test
  void preservesCaseAndExactIdentifier() {
    var t = Ticket.create("خطا", "نام کاربری: UserABC\nنمونه رخداد: AbC-123", "صدور", false, 0);
    ExplicitFields.extract(t);
    assertThat(t.fields).containsEntry("username", "UserABC").containsEntry("sample", "AbC-123");
  }
}
