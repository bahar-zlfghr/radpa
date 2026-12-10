package ir.riton.radpa;

import static org.assertj.core.api.Assertions.*;

import ir.riton.radpa.domain.*;
import java.util.*;
import org.junit.jupiter.api.*;

class WorkflowTest {
  Workflow engine = new Workflow();
  Ticket t;
  Knowledge k;
  long at = 1_900_000_000_000L;

  @BeforeEach
  void setup() {
    t =
        Ticket.create(
            "خطای ثبت پیش نویس صدور بیمه نامه",
            "ثبت پیش نویس صدور با خطا متوقف می شود",
            "صدور",
            false,
            at);
    k = new Knowledge();
    k.id = "sample";
    k.title = t.title;
    k.problem = t.description;
    k.module = "صدور";
    k.verified = true;
    k.source = "سابقه ساختگی";
    k.sourceQuote = "شناسه کاربری و مرحله بروز مشکل برای بررسی لازم بود.";
    k.solution = "مجوز توسط کارشناس بررسی شد.";
    k.requirements = new ArrayList<>(List.of("username", "step"));
    k.route = "support";
  }

  void analyze(long time) {
    engine.analyze(t, List.of(k), 30, time);
  }

  @Test
  void asksOnlyGroundedFieldsAndDeduplicates() {
    analyze(at);
    assertThat(t.phase).isEqualTo("waiting");
    assertThat(t.queue).isEqualTo("awaiting");
    assertThat(t.comments).hasSize(1);
    assertThat(t.comments.getFirst().evidenceIds()).containsExactly("sample");
    analyze(at + 1);
    assertThat(t.comments).hasSize(1);
  }

  @Test
  void partialReplyRestartsDeadlineAndCompleteIsSuggestionOnly() {
    analyze(at);
    long deadline = t.deadline;
    engine.reply(t, "", Map.of("username", "demo"), at + 1);
    analyze(at + 1);
    assertThat(t.deadline).isEqualTo(deadline + 1);
    engine.reply(t, "", Map.of("step", "ثبت"), at + 2);
    analyze(at + 2);
    assertThat(t.phase).isEqualTo("ready");
    assertThat(t.queue).isEqualTo("awaiting");
  }

  @Test
  void insufficientHistoryNeverGuesses() {
    k.verified = false;
    analyze(at);
    assertThat(t.phase).isEqualTo("support");
    assertThat(t.comments).isEmpty();
    assertThat(t.evidence.getFirst().solution()).isEmpty();
  }

  @Test
  void urgencyBypassesWaiting() {
    t.urgent = true;
    analyze(at);
    assertThat(t.phase).isEqualTo("support");
    assertThat(t.deadline).isNull();
    assertThat(t.comments).isEmpty();
  }

  @Test
  void expiryDoesNotReopenOrRepeatQuestions() {
    analyze(at);
    assertThat(engine.expire(t, t.deadline - 1)).isFalse();
    assertThat(engine.expire(t, t.deadline)).isTrue();
    analyze(at + 99999999);
    assertThat(t.phase).isEqualTo("support");
    assertThat(t.deadline).isNull();
    assertThat(t.comments).hasSize(1);
  }

  @Test
  void manualHandoverDoesNotReopen() {
    analyze(at);
    engine.handover(t, at + 1);
    analyze(at + 2);
    assertThat(t.phase).isEqualTo("support");
    assertThat(t.comments).hasSize(1);
  }

  @Test
  void humanOwnershipFreezesAllAutomaticTicketChanges() {
    analyze(at);
    engine.start(t, at + 1);
    var comments = List.copyOf(t.comments);
    var events = List.copyOf(t.events);
    var evidence = List.copyOf(t.evidence);
    var missing = List.copyOf(t.missing);
    analyze(at + 2);
    assertThat(t.phase).isEqualTo("handling");
    assertThat(t.queue).isEqualTo("support");
    assertThat(t.comments).isEqualTo(comments);
    assertThat(t.events).isEqualTo(events);
    assertThat(t.evidence).isEqualTo(evidence);
    assertThat(t.missing).isEqualTo(missing);
    assertThat(t.suggestions).hasSize(1);
    assertThat(engine.expire(t, at + 99999999)).isFalse();
  }

  @Test
  void manualReviewRefreshesSuggestionsWithoutReopeningResolvedTicket() {
    engine.start(t, at);
    engine.resolve(t, "علت ثبت‌شده", "راهکار ثبت‌شده", List.of(), "support", at + 1);
    var before = List.copyOf(t.suggestions);
    var comments = List.copyOf(t.comments);
    var events = List.copyOf(t.events);
    var queue = t.queue;
    analyze(at + 2);
    assertThat(t.suggestions).isEqualTo(before);

    engine.review(t, List.of(k), 30, at + 3);

    assertThat(t.phase).isEqualTo("resolved");
    assertThat(t.queue).isEqualTo(queue);
    assertThat(t.comments).isEqualTo(comments);
    assertThat(t.events).isEqualTo(events);
    assertThat(t.suggestions).singleElement().satisfies(s -> assertThat(s.evidence()).isNotEmpty());
  }

  @Test
  void recordedResolutionBecomesNewEvidence() {
    engine.start(t, at);
    var learned =
        engine.resolve(t, "مجوز نبود", "مجوز اصلاح شد", List.of("username"), "support", at + 1);
    var next = Ticket.create(t.title, t.description, t.module, false, at + 2);
    engine.analyze(next, List.of(learned), 30, at + 2);
    assertThat(next.missing).containsExactly("username");
    assertThat(learned.source).contains(t.key);
    assertThat(learned.sourceQuote).contains("مجوز اصلاح شد");
  }

  @Test
  void rejectsResolutionWithoutHumanAndUnknownField() {
    assertThatThrownBy(() -> engine.resolve(t, "a", "b", List.of(), "support", at))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> engine.reply(t, "", Map.of("invented", "x"), at))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(t.comments).isEmpty();
  }

  @Test
  void normalizesPersianLetters() {
    assertThat(Workflow.tokens("كاربر پیش‌نویس")).contains("کاربر", "پیش", "نویس");
  }
}
