package ir.riton.radpa;

import static org.assertj.core.api.Assertions.*;

import ir.riton.radpa.application.*;
import ir.riton.radpa.domain.*;
import ir.riton.radpa.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:qualitytest;DB_CLOSE_DELAY=-1",
      "radpa.scheduler-delay-ms=3600000"
    })
class QualityIntegrationTest {
  @Autowired KnowledgeRepository knowledge;
  @Autowired EvaluationRepository reports;
  @Autowired RadpaService service;
  @Autowired KnowledgeReviewService review;
  @Autowired EvaluationService evaluation;

  @BeforeEach
  void reset() {
    service.reset();
    reports.deleteAll();
  }

  Knowledge raw() {
    var k = new Knowledge();
    k.id = Model.id();
    k.title = "خطای ثبت درخواست در صدور";
    k.problem = "خطای ثبت درخواست در صدور";
    k.module = "صدور";
    k.source = "TEST · داده ساختگی آزمون";
    k.sourceQuote =
        "برای بررسی خطای ثبت درخواست، شناسه کاربری و نمونه رخداد لازم است. بررسی فنی پیشنهاد شد.";
    return knowledge.saveAndFlush(k);
  }

  KnowledgeReviewService.Review form(Knowledge k) {
    return new KnowledgeReviewService.Review(
        k.version,
        k.title,
        k.problem,
        "صدور",
        "بازبین آزمایشی",
        "خطای ثبت درخواست در صدور",
        List.of("خطا", "صدور"),
        List.of("username", "sample"),
        Map.of("username", "شناسه کاربری", "sample", "نمونه رخداد"),
        k.sourceQuote,
        "",
        "technical");
  }

  EvaluationService.Case sample(String heldout, List<String> gold) {
    return new EvaluationService.Case(
        "خطای ثبت درخواست در صدور",
        "خطای ثبت درخواست در صدور",
        "صدور",
        false,
        false,
        Map.of(),
        heldout,
        gold,
        "waiting");
  }

  @Test
  void approvalPreservesSourceAndStoresPerFieldQuotes() {
    var source = raw();
    var approved = review.approve(source.id, form(source));
    assertThat(knowledge.findById(source.id).orElseThrow().verified).isFalse();
    assertThat(approved.originId).isEqualTo(source.id);
    assertThat(approved.fieldEvidence).containsEntry("sample", "نمونه رخداد");
    assertThat(approved.reviewer).isEqualTo("بازبین آزمایشی");
    var t = Ticket.create(source.title, source.problem, "صدور", false, 0);
    new Workflow().analyze(t, List.of(approved), 30, 0);
    assertThat(t.requested).containsExactlyInAnyOrder("username", "sample");
  }

  @Test
  void rejectsFabricatedEvidenceAndMissingFieldEvidence() {
    var source = raw();
    var f = form(source);
    var forged =
        new KnowledgeReviewService.Review(
            f.version(),
            f.title(),
            f.problem(),
            f.module(),
            f.reviewer(),
            f.applicability(),
            f.matchTerms(),
            f.requirements(),
            Map.of("username", "شناسه کاربری", "sample", "این جمله در سابقه نیست"),
            f.sourceQuote(),
            f.solution(),
            f.route());
    assertThatThrownBy(() -> review.approve(source.id, forged))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(knowledge.count()).isEqualTo(3);
  }

  @Test
  void revokeRemovesAutomaticAuthority() {
    var s = raw();
    var approved = review.approve(s.id, form(s));
    review.revoke(approved.id, approved.version);
    var t = Ticket.create(s.title, s.problem, "صدور", false, 0);
    new Workflow().analyze(t, knowledge.findAll(), 30, 0);
    assertThat(t.comments).isEmpty();
    assertThat(t.phase).isEqualTo("support");
  }

  @Test
  void evaluationDoesNotMutateTicketsAndPersistsMetrics() {
    var s = raw();
    review.approve(s.id, form(s));
    long before = service.snapshot().tickets().size();
    var r =
        evaluation.evaluate("آزمون ساختگی", List.of(sample(null, List.of("username", "sample"))));
    var persisted = reports.findById(r.id).orElseThrow();
    var metrics = (Map<?, ?>) persisted.report.get("metrics");
    assertThat(((Number) metrics.get("correctQuestions")).intValue()).isEqualTo(2);
    assertThat(((Number) metrics.get("missedQuestions")).intValue()).isZero();
    assertThat(service.snapshot().tickets()).hasSize((int) before);
    assertThat(r.knowledgeFingerprint).hasSize(64);
  }

  @Test
  void heldOutSourceAndDerivedKnowledgeAreExcluded() {
    var s = raw();
    review.approve(s.id, form(s));
    var r = evaluation.evaluate("کنترل نشت", List.of(sample(s.id, List.of("username", "sample"))));
    var metrics = (Map<?, ?>) r.report.get("metrics");
    assertThat(metrics.get("missedQuestions")).isEqualTo(2);
    assertThat(metrics.get("precision")).isNull();
  }

  @Test
  void goldLabelsCannotChangePrediction() {
    var s = raw();
    review.approve(s.id, form(s));
    var a = evaluation.evaluate("مرجع یک", List.of(sample(null, List.of("username", "sample"))));
    var b = evaluation.evaluate("مرجع دو", List.of(sample(null, List.of("errorId"))));
    var ra = (List<?>) a.report.get("results");
    var rb = (List<?>) b.report.get("results");
    assertThat(((Map<?, ?>) ra.getFirst()).get("predictedQuestions"))
        .isEqualTo(((Map<?, ?>) rb.getFirst()).get("predictedQuestions"));
  }

  @Test
  void syntheticKnowledgeIsOptIn() {
    var c =
        new EvaluationService.Case(
            "خطای ثبت پیش‌نویس صدور بیمه‌نامه",
            "ثبت پیش نویس صدور بیمه نامه با خطا متوقف می شود",
            "صدور",
            false,
            false,
            Map.of(),
            null,
            List.of(),
            "support");
    var r = evaluation.evaluate("بدون داده نمایشی", List.of(c));
    var metrics = (Map<?, ?>) r.report.get("metrics");
    assertThat(metrics.get("correctPhases")).isEqualTo(1);
    assertThat(metrics.get("unnecessaryQuestions")).isEqualTo(0);
  }

  @Test
  void rawResultsCannotCrowdOutVerifiedKnowledge() {
    var s = raw();
    var approved = review.approve(s.id, form(s));
    var list = new ArrayList<Knowledge>();
    for (int i = 0; i < 20; i++) {
      var r = new Knowledge();
      r.id = "raw" + i;
      r.title = s.title;
      r.problem = s.problem;
      r.module = "صدور";
      list.add(r);
    }
    list.add(approved);
    var t = Ticket.create(s.title, s.problem, "صدور", false, 0);
    new Workflow().analyze(t, list, 30, 0);
    assertThat(t.phase).isEqualTo("waiting");
    assertThat(t.requested).contains("sample");
  }

  @Test
  void conflictingVerifiedChecklistsCauseAbstention() {
    var s = raw();
    var a = review.approve(s.id, form(s));
    var b = new Knowledge();
    b.id = Model.id();
    b.title = a.title;
    b.problem = a.problem;
    b.module = a.module;
    b.verified = true;
    b.sourceQuote = s.sourceQuote;
    b.requirements = List.of("errorId");
    var t = Ticket.create(s.title, s.problem, "صدور", false, 0);
    new Workflow().analyze(t, List.of(a, b), 30, 0);
    assertThat(t.comments).isEmpty();
    assertThat(t.phase).isEqualTo("support");
  }

  @Test
  void applicabilityTermsAreRequiredForAutomaticQuestions() {
    var s = raw();
    var approved = review.approve(s.id, form(s));
    approved.matchTerms = List.of("بازخرید");
    var t = Ticket.create(s.title, s.problem, "صدور", false, 0);
    new Workflow().analyze(t, List.of(approved), 30, 0);
    assertThat(t.comments).isEmpty();
  }
}
