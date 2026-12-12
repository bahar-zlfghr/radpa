package ir.riton.radpa.application;

import static ir.riton.radpa.application.JiraDeliveryDiagnostics.Operation.*;
import static ir.riton.radpa.application.JiraDeliveryDiagnostics.report;
import static ir.riton.radpa.domain.ClosureReviewState.*;

import ir.riton.radpa.application.port.DeliveryExecutor;
import ir.riton.radpa.application.port.JiraClosureGateway;
import ir.riton.radpa.domain.ClosureReviewState;
import ir.riton.radpa.domain.DeliveryResult.*;
import ir.riton.radpa.domain.JiraClosureReview.*;
import ir.riton.radpa.domain.Knowledge;
import ir.riton.radpa.domain.Ticket;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.persistence.JiraClosureReviewRepository;
import ir.riton.radpa.persistence.KnowledgeRepository;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class JiraClosureReviews {
  private final DeliveryExecutor deliveries;
  private final JiraClosureReviewRepository reviews;
  private final KnowledgeRepository knowledge;

  public JiraClosureReviews(
      JiraClosureReviewRepository reviews,
      KnowledgeRepository knowledge,
      DeliveryExecutor deliveries) {
    this.deliveries = deliveries;
    this.reviews = reviews;
    this.knowledge = knowledge;
  }

  public Template template() {
    return reviews
        .latestTemplate()
        .orElseGet(
            () ->
                new Template(
                    1,
                    List.of(
                        new Item(
                            "resolutionRecorded", "اقدام انجام‌شده در نتیجه ثبت شده است.", true),
                        new Item("evidenceReviewed", "شواهد و سوابق مرتبط بررسی شده‌اند.", true),
                        new Item(
                            "reuseReviewed",
                            "شرایط استفادهٔ دوباره از نتیجه بررسی شده است.",
                            true))));
  }

  @Transactional
  public Template saveTemplate(String actor, long expectedVersion, List<Item> items) {
    if (template().version() != expectedVersion)
      throw conflict("قالب تغییر کرده است؛ دوباره آن را بخوانید.");
    if (items == null
        || items.isEmpty()
        || items.size() > 20
        || items.stream()
            .anyMatch(
                i ->
                    i == null
                        || i.id() == null
                        || !i.id().matches("[a-zA-Z][a-zA-Z0-9_]{0,39}")
                        || i.label() == null
                        || i.label().isBlank()
                        || i.label().length() > 200)
        || items.stream().map(Item::id).distinct().count() != items.size())
      throw new IllegalArgumentException("اقلام چک‌لیست معتبر نیستند.");
    reviews.insertTemplate(actor, new Template(expectedVersion + 1, List.copyOf(items)));
    return new Template(expectedVersion + 1, List.copyOf(items));
  }

  /** Called inside serialized intake. Initial closed history is not treated as a fresh closure. */
  @Transactional
  public void observe(IntakeIssue issue, Ticket local) {
    var previous = reviews.lifecycle(issue.id());
    if (previous.isEmpty()) {
      reviews.insertLifecycle(issue.id(), issue.summary().key(), issue.closed());
      return;
    }
    if (previous.get().closed() == issue.closed()) return;
    int cycle = previous.get().cycle() + (issue.closed() ? 1 : 0);
    reviews.updateLifecycle(issue.id(), issue.closed(), cycle);
    if (!issue.closed()) {
      reviews.reopenDrafts(issue.id());
      return;
    }
    reviews.insertPending(
        UUID.randomUUID().toString(),
        issue.id(),
        issue.summary().key(),
        cycle,
        local == null ? null : local.handledBy,
        template(),
        System.currentTimeMillis());
  }

  public List<Review> list(String username) {
    return list(username, 0);
  }

  public List<Review> list(String username, int offset) {
    if (offset < 0) throw new IllegalArgumentException("شمارهٔ صفحه معتبر نیست.");
    return reviews.list(username, offset);
  }

  public List<Review> pending(String username) {
    return pending(username, 0);
  }

  public List<Review> pending(String username, int offset) {
    if (offset < 0) throw new IllegalArgumentException("شمارهٔ صفحه معتبر نیست.");
    return reviews.pending(username, offset);
  }

  public Review get(String username, String id) {
    return reviews
        .findVisible(username, id)
        .orElseThrow(() -> conflict("چک‌لیست پیدا نشد یا متعلق به کارشناس دیگری است."));
  }

  @Transactional
  public Review claim(String username, String id, long version) {
    if (!reviews.claim(username, id, version))
      throw conflict("چک‌لیست قبلاً واگذار شده یا تغییر کرده است.");
    return get(username, id);
  }

  @Transactional
  public Review draft(String username, String id, long version, Answers answers) {
    var review = get(username, id);
    requireOwner(username, review);
    requireTransition(review, DRAFT);
    validate(review, answers, false);
    if (!reviews.saveDraft(username, id, version, answers, System.currentTimeMillis()))
      throw conflict("چک‌لیست تغییر کرده یا تیکت بازگشایی شده است.");
    return get(username, id);
  }

  @Transactional
  public Review submit(
      String username, String id, long version, Answers answers, IntakeIssue live) {
    var review = get(username, id);
    requireOwner(username, review);
    requireTransition(review, SUBMITTED);
    validate(review, answers, true);
    if (!live.closed() || !review.issueId().equals(live.id()) || !currentCycle(review))
      throw conflict("تیکت باز است یا دورهٔ بسته‌شدن تغییر کرده است.");
    if (!reviews.submit(username, id, version, answers, System.currentTimeMillis()))
      throw conflict("نسخهٔ چک‌لیست قدیمی است.");
    String knowledgeId = UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8)).toString();
    if (!knowledge.existsById(knowledgeId)) {
      var k = new Knowledge();
      k.id = knowledgeId;
      k.title =
          answers.problemSummary().substring(0, Math.min(180, answers.problemSummary().length()));
      k.problem = answers.problemSummary();
      k.cause = answers.cause();
      k.solution = answers.solution();
      k.module =
          live.summary().product().substring(0, Math.min(100, live.summary().product().length()));
      k.source = review.issueKey() + " · نتیجهٔ کارشناس در چک‌لیست دورهٔ " + review.cycle();
      k.sourceQuote =
          "مسئله: "
              + answers.problemSummary()
              + "؛ اقدام ثبت‌شده: "
              + answers.solution()
              + (answers.cause().isBlank() ? "" : "؛ علت ثبت‌شده: " + answers.cause());
      k.verified =
          false; // Recorded resolution is retrievable; reusable automation rules need knowledge
      // review.
      k.createdAt = System.currentTimeMillis();
      knowledge.save(k);
    }
    return get(username, id);
  }

  public Review publish(JiraClosureGateway jira, String username, String id) {
    var r = get(username, id);
    requireOwner(username, r);
    if (r.state() == PUBLISHED) return r;
    if ((r.state() != SUBMITTED && r.state() != PUBLISHING) || !currentCycle(r))
      throw conflict("نتیجهٔ ثبت‌شدهٔ همین دوره لازم است.");
    String marker = "[RADPA-CLOSURE:v1:" + id + "]";
    jira.requireClosedForReview(r.issueKey(), r.issueId());
    if (r.state() == PUBLISHING) {
      if (!jira.hasInternalNote(r.issueKey(), marker))
        throw conflict("نتیجهٔ انتشار هنوز مشخص نیست؛ بدون ارسال دوباره، بعداً تطبیق دهید.");
    } else {
      requireTransition(r, PUBLISHING);
      if (!reviews.claimPublication(id)) throw conflict("انتشار در حال انجام است.");
      var result =
          deliveries.execute(
              id,
              () -> {
                jira.publishClosureNote(r.issueKey(), r.issueId(), marker, render(r, username));
                return Boolean.TRUE;
              });
      if (!(result instanceof Confirmed<?>)) {
        report(CLOSURE_INTERNAL_NOTE, result);
        if (result instanceof Rejected<?>) {
          reviews.rejectPublication(id);
          throw conflict("انتشار رد شد؛ پس از رفع علت، دوباره اقدام کنید.");
        }
        throw conflict("نتیجهٔ انتشار مشخص نیست؛ فقط تطبیق دهید و دوباره ارسال نکنید.");
      }
    }
    reviews.completePublication(id);
    return get(username, id);
  }

  private void requireTransition(Review review, ClosureReviewState target) {
    if (!review.state().canTransitionTo(target))
      throw conflict("این تغییر وضعیت برای چک‌لیست مجاز نیست.");
  }

  private boolean currentCycle(Review r) {
    return reviews.isCurrentClosedCycle(r);
  }

  private void requireOwner(String user, Review r) {
    if (!user.equals(r.owner())) throw conflict("ابتدا مسئولیت این چک‌لیست را بپذیرید.");
  }

  private void validate(Review r, Answers a, boolean finalizing) {
    if (a == null
        || a.checks() == null
        || a.problemSummary() == null
        || a.cause() == null
        || a.solution() == null
        || a.problemSummary().length() > 500
        || a.cause().length() > 3000
        || a.solution().length() > 6000
        || a.checks().keySet().stream()
            .anyMatch(k -> r.items().stream().noneMatch(i -> i.id().equals(k))))
      throw new IllegalArgumentException("مقادیر چک‌لیست معتبر نیستند.");
    if (finalizing
        && (a.problemSummary().strip().length() < 10
            || a.solution().isBlank()
            || r.items().stream()
                .filter(Item::required)
                .anyMatch(i -> !Boolean.TRUE.equals(a.checks().get(i.id())))))
      throw new IllegalArgumentException(
          "شرح مسئله، اقدام انجام‌شده و گزینه‌های الزامی را تکمیل کنید؛ علت نامعلوم می‌تواند خالی"
              + " بماند.");
  }

  private String render(Review r, String actor) {
    return "نتیجهٔ رسیدگی ردپا\nنسخهٔ قالب: "
        + r.templateVersion()
        + " · دورهٔ بسته‌شدن: "
        + r.cycle()
        + "\nثبت‌کننده: "
        + actor
        + "\nمسئله: "
        + r.answers().problemSummary()
        + "\nعلت ثبت‌شده: "
        + (r.answers().cause().isBlank() ? "ثبت نشده" : r.answers().cause())
        + "\nاقدام انجام‌شده: "
        + r.answers().solution()
        + "\nبررسی‌ها:\n"
        + String.join(
            "\n",
            r.items().stream()
                .map(
                    i ->
                        (Boolean.TRUE.equals(r.answers().checks().get(i.id())) ? "✓ " : "— ")
                            + i.label())
                .toList());
  }

  private ResponseStatusException conflict(String message) {
    return new ResponseStatusException(HttpStatus.CONFLICT, message);
  }
}
