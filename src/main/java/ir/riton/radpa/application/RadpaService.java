package ir.riton.radpa.application;

import ir.riton.radpa.domain.*;
import ir.riton.radpa.integration.jira.JiraIntakeReader;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.persistence.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RadpaService {
  private final TicketRepository tickets;
  private final KnowledgeRepository knowledge;
  private final SettingsRepository settings;
  private final Workflow workflow = new Workflow();
  private final JiraSourceCache sources;
  private final JiraIntakeReader jiraReader;
  private final boolean jiraDesk;
  private final JiraIntakeService intake;
  private final DemoAdministration demo;
  private final TicketDeadlines deadlines;

  public RadpaService(
      TicketRepository tickets,
      KnowledgeRepository knowledge,
      SettingsRepository settings,
      List<JiraIntakeReader> readers,
      @Value("${radpa.jira.provider}") String provider,
      @Value("${radpa.jira.intake-enabled:false}") boolean jiraDesk,
      JiraIntakeService intake,
      JiraSourceCache sources,
      DemoAdministration demo,
      TicketDeadlines deadlines) {
    this.tickets = tickets;
    this.knowledge = knowledge;
    this.settings = settings;
    this.jiraDesk = jiraDesk;
    this.intake = intake;
    this.sources = sources;
    this.demo = demo;
    this.deadlines = deadlines;
    jiraReader =
        readers.stream()
            .filter(reader -> provider.equals(reader.provider()))
            .findFirst()
            .orElse(null);
  }

  public record State(
      int version,
      List<Ticket> tickets,
      List<Knowledge> knowledge,
      Map<String, Integer> settings,
      boolean jiraDesk,
      long offset,
      long serverTime) {}

  @Transactional(readOnly = true)
  public State snapshot() {
    var s = settings.findById(1).orElseThrow();
    var cases = tickets.findAllByOrderByCreatedAtDesc();
    for (var ticket : cases) {
      if (ticket.isJira()) ticket.jiraTitle = sources.get(ticket.jiraIssueId);
    }
    return new State(
        2,
        cases,
        knowledge.findAllByOrderByCreatedAtDesc(),
        Map.of("waitMinutes", s.waitMinutes),
        jiraDesk,
        s.timeOffset,
        System.currentTimeMillis());
  }

  private Settings lock() {
    return settings.lockSettings().orElseThrow();
  }

  private long now(Settings s) {
    return Math.addExact(System.currentTimeMillis(), s.timeOffset);
  }

  private Ticket ticket(String id, long version) {
    var t =
        tickets
            .lockById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "تیکت پیدا نشد."));
    if (t.version != version)
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "تیکت تغییر کرده است؛ صفحه را تازه‌سازی و دوباره تلاش کنید.");
    return t;
  }

  @Transactional
  public String create(String title, String description, String module, boolean urgent) {
    var s = lock();
    var t = Ticket.create(title, description, module, urgent, now(s));
    t.audit("درخواست در محیط نمونه ثبت شد.", now(s), "human");
    workflow.analyze(t, knowledge.findAllByOrderByCreatedAtDesc(), s.waitMinutes, now(s));
    tickets.save(t);
    return t.id;
  }

  public void receiveJira(IntakeIssue issue, boolean inHumanWorkflow) {
    intake.receiveJira(issue, inHumanWorkflow);
  }

  public IntakeIssue jiraContent(String id) {
    var ticket =
        tickets
            .findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "تیکت پیدا نشد."));
    if (!ticket.isJira()) return null;
    if (jiraReader == null || !jiraReader.configured())
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE, "اتصال جیرا در دسترس نیست.");
    var issue = jiraReader.readForIntake(ticket.key);
    if (!ticket.jiraIssueId.equals(issue.id()))
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "منبع پرونده در جیرا پیدا نشد.");
    sources.put(issue.id(), issue.summary().title());
    return issue;
  }

  public JiraReference jiraReference(String id) {
    var ticket =
        tickets
            .findById(id)
            .filter(Ticket::isJira)
            .orElseThrow(
                () ->
                    new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "این پرونده منبع جیرا ندارد."));
    return new JiraReference(ticket.key, ticket.jiraIssueId);
  }

  public record JiraReference(String key, String issueId) {}

  @Transactional(readOnly = true)
  public boolean jiraHumanStarted(String issueId) {
    return tickets
        .findByJiraIssueId(issueId)
        .map(t -> t.humanStarted || "resolved".equals(t.phase))
        .orElse(false);
  }

  public void confirmJiraClarification(String issueId, JiraCustomerMessages.WaitReceipt receipt) {
    intake.confirmJiraClarification(issueId, receipt);
  }

  @Transactional(readOnly = true)
  public JiraTicketReview.Analysis groundedCustomerReview(
      String id, JiraTicketReview.Analysis analysis) {
    var t = tickets.findById(id).orElseThrow();
    var readiness = JiraTicketReview.Readiness.INSUFFICIENT_EVIDENCE;
    String question = "";
    if (!t.humanStarted && !t.urgent && !t.followupClosed) {
      if ("ready".equals(t.phase)) readiness = JiraTicketReview.Readiness.COMPLETE;
      if ("waiting".equals(t.phase) && !t.missing.isEmpty()) {
        readiness = JiraTicketReview.Readiness.INCOMPLETE;
        question =
            "لطفاً "
                + String.join("، ", t.missing.stream().map(Model.FIELD_LABELS::get).toList())
                + " را اعلام فرمایید.";
      }
    }
    return new JiraTicketReview.Analysis(
        analysis.source(),
        analysis.summary(),
        question,
        analysis.similar(),
        analysis.revision(),
        analysis.supportLinks(),
        readiness);
  }

  @Transactional(readOnly = true)
  public boolean jiraLogPending(String issueId) {
    return tickets
        .findByJiraIssueId(issueId)
        .filter(t -> !t.humanStarted && t.jiraLogCommentId == null)
        .isPresent();
  }

  @Transactional
  public void recordJiraLog(String issueId, String commentId) {
    var config = lock();
    tickets
        .findByJiraIssueId(issueId)
        .ifPresent(
            ticket -> {
              if (Objects.equals(ticket.jiraLogCommentId, commentId)) return;
              ticket.jiraLogCommentId = commentId;
              ticket.audit("خلاصهٔ لاگ در کامنت داخلی جیرا ثبت شد.", now(config), "internal");
            });
  }

  @Transactional
  public void command(
      String id,
      long version,
      String command,
      String text,
      Map<String, String> fields,
      String cause,
      String solution,
      List<String> required,
      String route) {
    command(id, version, command, text, fields, cause, solution, required, route, null);
  }

  @Transactional
  public void command(
      String id,
      long version,
      String command,
      String text,
      Map<String, String> fields,
      String cause,
      String solution,
      List<String> required,
      String route,
      IntakeIssue source) {
    command(id, version, command, text, fields, cause, solution, required, route, source, null);
  }

  @Transactional
  public void command(
      String id,
      long version,
      String command,
      String text,
      Map<String, String> fields,
      String cause,
      String solution,
      List<String> required,
      String route,
      IntakeIssue source,
      String actor) {
    var s = lock();
    var t = ticket(id, version);
    long at = now(s);
    switch (command) {
      case "analyze" -> {
        if (t.isJira()) {
          if (source == null || !t.jiraIssueId.equals(source.id()))
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "شرح تیکت را از جیرا بخوانید.");
          t.jiraTitle = source.summary().title();
          t.jiraDescription = source.description();
        }
        workflow.review(t, knowledge.findAllByOrderByCreatedAtDesc(), s.waitMinutes, at);
      }
      case "start" -> {
        if (t.handledBy != null && actor != null && !t.handledBy.equals(actor))
          throw new ResponseStatusException(
              HttpStatus.CONFLICT, "رسیدگی این پرونده به کارشناس دیگری تعلق دارد.");
        workflow.start(t, at);
        if (actor != null) t.handledBy = actor;
      }
      case "handover" -> workflow.handover(t, at);
      case "reply" -> {
        if (t.isJira())
          throw new IllegalArgumentException("پاسخ این پرونده از جیرا دریافت می‌شود.");
        workflow.reply(t, text, fields, at);
        workflow.analyze(t, knowledge.findAllByOrderByCreatedAtDesc(), s.waitMinutes, at);
      }
      case "resolve" -> knowledge.save(workflow.resolve(t, cause, solution, required, route, at));
      default -> throw new IllegalArgumentException("عملیات نامعتبر است.");
    }
    tickets.flush();
  }

  @Transactional
  public void configure(int minutes) {
    var s = lock();
    s.waitMinutes = minutes;
  }

  public int expireDue() {
    return deadlines.expireDue();
  }

  public void advance() {
    demo.advance();
  }

  public void initialize() {
    demo.initialize();
  }

  public void reset() {
    demo.reset();
  }
}
