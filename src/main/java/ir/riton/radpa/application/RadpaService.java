package ir.riton.radpa.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.*;
import ir.riton.radpa.integration.jira.JiraContent;
import ir.riton.radpa.integration.jira.JiraIntakeReader;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.persistence.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RadpaService {
  private static final Pattern JIRA_PRODUCT =
      Pattern.compile("(?im)^\\h*Product\\h*:\\h*(\\S[^\\r\\n]*)");
  private final TicketRepository tickets;
  private final KnowledgeRepository knowledge;
  private final SettingsRepository settings;
  private final ObjectMapper mapper;
  private final ImportGuardRepository importGuard;
  private final Workflow workflow = new Workflow();
  private final Map<String, String> jiraTitles = new ConcurrentHashMap<>();
  private final JiraIntakeReader jiraReader;
  private final boolean jiraDesk;
  private final JiraClosureReviews closureReviews;
  private final JiraHandoverOutboxRepository handovers;

  @Value("${radpa.jira.urgent-priorities:Highest}")
  private List<String> urgentPriorities = List.of("Highest");

  public RadpaService(
      TicketRepository t,
      KnowledgeRepository k,
      SettingsRepository s,
      ObjectMapper m,
      ImportGuardRepository guard,
      List<JiraIntakeReader> readers,
      @Value("${radpa.jira.provider}") String provider,
      @Value("${radpa.jira.intake-enabled:false}") boolean jiraDesk,
      JiraClosureReviews closureReviews,
      JiraHandoverOutboxRepository handovers) {
    this.closureReviews = closureReviews;
    this.handovers = handovers;
    tickets = t;
    knowledge = k;
    settings = s;
    mapper = m;
    importGuard = guard;
    jiraReader =
        readers.stream()
            .filter(reader -> provider.equals(reader.provider()))
            .findFirst()
            .orElse(null);
    this.jiraDesk = jiraDesk;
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
      if (ticket.isJira()) ticket.jiraTitle = jiraTitles.get(ticket.jiraIssueId);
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

  @Transactional
  public void receiveJira(IntakeIssue issue, boolean inHumanWorkflow) {
    var s = lock();
    var ticket = tickets.findByJiraIssueId(issue.id()).orElse(null);
    boolean newTicket = ticket == null;
    if (newTicket && issue.closed()) {
      closureReviews.observe(issue, null);
      return;
    }
    jiraTitles.put(issue.id(), issue.summary().title());

    long at = now(s);
    if (newTicket) {
      var product = JIRA_PRODUCT.matcher(issue.description());
      var module = product.find() ? limit(product.group(1).strip(), 100) : "نامشخص";
      ticket = Ticket.create(issue.summary().key(), "", module, urgent(issue), at);
      ticket.key = issue.summary().key();
      ticket.jiraIssueId = issue.id();
      ticket.audit("درخواست از جیرا دریافت شد.", at, "internal");
    }

    closureReviews.observe(issue, ticket);
    if ("resolved".equals(ticket.phase)) {
      if (issue.closed()) return;
      // A reopened case remains under explicit human ownership; never silently restart the bot.
      ticket.phase = "handling";
      ticket.humanStarted = true;
      ticket.followupClosed = true;
      ticket.queue = "support";
      ticket.deadline = null;
      ticket.audit(
          "تیکت در جیرا بازگشایی شد؛ رسیدگی در اختیار کارشناس باقی ماند.", now(s), "internal");
    }
    boolean started = (inHumanWorkflow || issue.closed()) && !ticket.humanStarted;
    if (started) workflow.start(ticket, at);

    if (ticket.jiraReplyIds == null) ticket.jiraReplyIds = new LinkedHashSet<>();
    boolean hasNewReply = false;
    for (var reply : issue.replies()) {
      hasNewReply |= ticket.jiraReplyIds.add(reply.id());
    }

    ticket.jiraTitle = issue.summary().title();
    ticket.jiraDescription = issue.description();
    var fingerprint = JiraContent.fingerprint(issue);
    boolean contentChanged = !fingerprint.equals(ticket.jiraContentHash);
    if (contentChanged && !ticket.humanStarted) {
      if (ticket.followupClosed && handovers.hasUndelivered(issue.id())) {
        // New source content before remote handover must be reassessed, not overwritten by an
        // expired snapshot.
        ticket.followupClosed = false;
        handovers.cancel(issue.id());
      }
      ticket.urgent = urgent(issue);
      if (!issue.summary().product().isBlank())
        ticket.module = limit(issue.summary().product(), 100);
      // Rebuild from the current source, including edits and deleted replies. Never retain stale
      // values.
      ticket.fields.clear();
      ticket.deadline = null;
      ticket.waitingSince = null;
      var replyText =
          issue.replies().stream()
              .map(JiraIntakeReader.CustomerReply::body)
              .collect(Collectors.joining("\n"));
      ExplicitFields.extract(ticket.fields, issue.description() + "\n" + replyText);
    }
    ticket.jiraContentHash = fingerprint;
    if (newTicket || contentChanged || hasNewReply || started)
      workflow.analyze(ticket, knowledge.findAllByOrderByCreatedAtDesc(), s.waitMinutes, at);
    if (newTicket) tickets.save(ticket);
  }

  private boolean urgent(IntakeIssue issue) {
    return urgentPriorities.stream()
        .filter(value -> !value.isBlank())
        .anyMatch(value -> value.strip().equalsIgnoreCase(issue.summary().priority()));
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
    jiraTitles.put(issue.id(), issue.summary().title());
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

  @Transactional
  public void confirmJiraClarification(String issueId, JiraCustomerMessages.WaitReceipt receipt) {
    if (receipt == null) return;
    var config = lock();
    tickets
        .findByJiraIssueId(issueId)
        .ifPresent(
            t -> {
              if (t.humanStarted
                  || t.urgent
                  || t.followupClosed
                  || !"waiting".equals(t.phase)
                  || !Objects.equals(t.jiraContentHash, receipt.contentHash())) return;
              if (t.waitingSince != null && t.waitingSince >= receipt.postedAt()) return;
              t.waitingSince = receipt.postedAt();
              t.deadline = Math.addExact(receipt.postedAt(), config.waitMinutes * 60_000L);
              t.audit(
                  "مهلت انتظار از ثبت موفق درخواست تکمیل اطلاعات در جیرا آغاز شد.",
                  now(config),
                  "internal");
            });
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

  private static String limit(String value, int maxLength) {
    if (value.length() <= maxLength) return value;
    int end = Character.isHighSurrogate(value.charAt(maxLength - 1)) ? maxLength - 1 : maxLength;
    return value.substring(0, end);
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

  @Transactional
  public int expireDue() {
    var s = settings.lockSettings().orElse(null);
    if (s == null) return 0;
    return expireAt(now(s));
  }

  private int expireAt(long at) {
    int count = 0;
    for (var t : tickets.findByPhaseAndDeadlineLessThanEqual("waiting", at)) {
      if (workflow.expire(t, at)) {
        count++;
        if (t.isJira()) handovers.enqueue(t.jiraIssueId, System.currentTimeMillis());
      }
    }
    return count;
  }

  @Transactional
  public void advance() {
    var s = lock();
    s.timeOffset = Math.addExact(s.timeOffset, (s.waitMinutes + 1) * 60000L);
    expireAt(now(s));
  }

  @Transactional
  public void initialize() {
    if (settings.existsById(1)) return;
    settings.saveAndFlush(new Settings());
    seed();
  }

  @Transactional
  public void reset() {
    importGuard.lockImport().orElseThrow();
    lock();
    tickets.deleteAllInBatch();
    jiraTitles.clear();
    knowledge.deleteAllInBatch();
    var s = settings.findById(1).orElseThrow();
    s.waitMinutes = 30;
    s.timeOffset = 0;
    seed();
  }

  private void seed() {
    try (var in = new ClassPathResource("seed.json").getInputStream()) {
      var seed = mapper.readTree(in);
      long at = System.currentTimeMillis();
      int i = 0;
      for (var n : seed.get("tickets")) {
        var t = mapper.treeToValue(n, Ticket.class);
        t.id = Model.id();
        t.key = "DEMO-" + t.id.substring(0, 8).toUpperCase(Locale.ROOT);
        t.createdAt = at - i++;
        t.events.clear();
        t.audit("تیکت آموزشی ساختگی برای مرور سناریو آماده شد.", at, "internal");
        tickets.save(t);
      }
      for (var n : seed.get("knowledge")) {
        var k = mapper.treeToValue(n, Knowledge.class);
        k.createdAt = at - i++;
        knowledge.save(k);
      }
    } catch (IOException ex) {
      throw new IllegalStateException("Cannot load synthetic seed", ex);
    }
  }
}
