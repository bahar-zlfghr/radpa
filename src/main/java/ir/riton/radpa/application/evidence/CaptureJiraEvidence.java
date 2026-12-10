package ir.riton.radpa.application.evidence;

import static ir.riton.radpa.application.evidence.EvidenceCapturePorts.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public final class CaptureJiraEvidence {
  private final JiraGateway jira;
  private final EvidenceSource evidence;
  private final EvidenceState evidenceState;
  private final long windowMinutes;
  private final int maxCommentChars;
  private final int maxAttachmentBytes;
  private final ObjectMapper objectMapper = new ObjectMapper();

  @Autowired
  public CaptureJiraEvidence(JiraGateway jira, EvidenceSource evidence, EvidenceState evidenceState,
      @Value("${radpa.elastic.window-minutes:5}") long windowMinutes,
      @Value("${radpa.jira.evidence-comment-max-chars:28000}") int maxCommentChars,
      @Value("${radpa.jira.evidence-max-attachment-bytes:52428800}") int maxAttachmentBytes) {
    this.jira = jira;
    this.evidence = evidence;
    this.evidenceState = evidenceState;
    this.windowMinutes = Math.max(1, Math.min(windowMinutes, 60));
    this.maxCommentChars = Math.max(1000, Math.min(maxCommentChars, 28000));
    this.maxAttachmentBytes = Math.max(1024, maxAttachmentBytes);
  }

  public CaptureJiraEvidence(JiraGateway jira, EvidenceSource evidence, EvidenceState evidenceState,
      long windowMinutes, int maxCommentChars) {
    this(jira, evidence, evidenceState, windowMinutes, maxCommentChars, 52428800);
  }

  public CaptureResult capture(String issueKey) {
    return capture(issueKey, null);
  }

  public synchronized CaptureResult capture(String issueKey, String expectedIssueId) {
    if (issueKey == null || !issueKey.matches("[A-Z][A-Z0-9]{1,19}-[1-9][0-9]{0,15}")) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "کلید تیکت جیرا معتبر نیست.");
    }
    var ticket = jira.read(issueKey, expectedIssueId);
    String marker = ticket.marker();
    var previous = jira.findExisting(issueKey, marker);
    if (previous.isPresent()) {
      evidenceState.recordPublished(issueKey, previous.get().id());
      return result(issueKey, ticket, previous.get());
    }

    evidenceState.requireBeforeHumanWork(issueKey, ticket.jiraStatus());

    if (ticket.requestId() == null && ticket.traceId() == null
        && (blank(ticket.service()) || blank(ticket.environment()) || ticket.occurredAt() == null)) {
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
          "برای جست‌وجوی بدون شناسه، سرویس، محیط و زمان رخداد باید در شرح تیکت مشخص باشند.");
    }
    var criteria = new EvidenceCriteria(ticket.requestId(), ticket.traceId(), ticket.service(),
        ticket.environment(), ticket.occurredAt(), windowMinutes);
    var snapshot = evidence.search(criteria);
    String body = render(marker, snapshot);

    // R-06: refresh Jira and local state after remote reads and immediately before the write.
    var fresh = jira.read(issueKey, expectedIssueId);
    if (!ticket.equals(fresh)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,
          "تیکت Jira هنگام جست‌وجوی شواهد تغییر کرد؛ برای جلوگیری از ثبت شاهد قدیمی دوباره بررسی کنید.");
    }
    evidenceState.requireBeforeHumanWork(issueKey, fresh.jiraStatus());
    byte[] attachment = attachment(ticket, snapshot);
    if (attachment.length > maxAttachmentBytes) {
      throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
          "بستهٔ شواهد از سقف پیوست تنظیم‌شده بیشتر است؛ هیچ چیزی در Jira ثبت نشد.");
    }
    var published = jira.addInternalEvidence(issueKey, ticket.serviceDeskId(), body,
        issueKey.toLowerCase(Locale.ROOT) + "-evidence.json", attachment);
    evidenceState.recordPublished(issueKey, published.id());
    return result(issueKey, ticket, published);
  }

  private static CaptureResult result(String issueKey, JiraTicket ticket, PublishedComment comment) {
    return new CaptureResult(issueKey, ticket.requestId(), ticket.traceId(), comment.id(),
        comment.body(), comment.alreadyPosted());
  }

  private String render(String marker, EvidenceSnapshot snapshot) {
    var body = new StringBuilder(marker).append("\n")
        .append("بازهٔ رخدادهای بازیابی‌شده: ").append(snapshot.from()).append(" تا ").append(snapshot.to()).append("\n")
        .append(snapshot.fallbackMatch()
            ? "تطبیق بر اساس سرویس، محیط و زمان انجام شد؛ شناسهٔ هم‌بستگی در تیکت نبود.\n"
            : "تطبیق بر اساس شناسهٔ هم‌بستگی انجام شد؛ برای بازیابی لاگ‌های باقی‌مانده در ایندکس محدودیت زمانی اعمال نشد.\n");
    appendAnalysis(body, snapshot);
    appendTimeline(body, snapshot);
    appendMetricChanges(body, snapshot.metrics());
    appendSection(body, "لاگ‌ها", snapshot.logs());
    appendSection(body, "تریس‌ها و استک‌تریس", snapshot.traces());
    appendSection(body, "متریک‌ها", snapshot.metrics());
    if (snapshot.logs().isEmpty() && snapshot.traces().isEmpty() && snapshot.metrics().isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "برای این تیکت شاهد قابل ثبت پیدا نشد.");
    }
    if (body.length() > maxCommentChars) {
      throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
          "خلاصهٔ شواهد از سقف کامنت Jira بیشتر است؛ برای جلوگیری از ثبت ناقص، چیزی منتشر نشد.");
    }
    return body.toString();
  }

  private byte[] attachment(JiraTicket ticket, EvidenceSnapshot snapshot) {
    try {
      var payload = Map.ofEntries(Map.entry("issueKey", ticket.issueKey()),
          Map.entry("requestId", value(ticket.requestId())), Map.entry("traceId", value(ticket.traceId())),
          Map.entry("service", value(ticket.service())), Map.entry("environment", value(ticket.environment())),
          Map.entry("windowFrom", snapshot.from().toString()), Map.entry("windowTo", snapshot.to().toString()),
          Map.entry("fallbackMatch", snapshot.fallbackMatch()), Map.entry("logs", rows(snapshot.logs())),
          Map.entry("traces", rows(snapshot.traces())), Map.entry("metrics", rows(snapshot.metrics())));
      return objectMapper.writeValueAsBytes(payload);
    } catch (JsonProcessingException failure) {
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
          "ساخت بستهٔ شواهد ناموفق بود؛ چیزی در Jira ثبت نشد.");
    }
  }

  private List<Map<String, Object>> rows(List<EvidenceItem> items) throws JsonProcessingException {
    var rows = new ArrayList<Map<String, Object>>();
    for (EvidenceItem item : items) {
      rows.add(Map.ofEntries(Map.entry("timestamp", value(item.timestamp())),
          Map.entry("service", value(item.service())), Map.entry("environment", value(item.environment())),
          Map.entry("level", value(item.level())), Map.entry("errorType", value(item.errorType())),
          Map.entry("message", value(item.message())), Map.entry("stackTrace", value(item.stackTrace())),
          Map.entry("correlationId", value(item.correlationId())), Map.entry("operation", value(item.operation())),
          Map.entry("durationMicros", value(item.durationMicros())), Map.entry("outcome", value(item.outcome())),
          Map.entry("metrics", item.metrics()), Map.entry("rawSource", objectMapper.readTree(item.rawDocument()))));
    }
    return List.copyOf(rows);
  }

  private static String value(String value) { return value == null ? "" : value; }

  private static String shortValue(String value, int limit) {
    return value.length() <= limit ? value : value.substring(0, limit) + "… [بخش کامل در پیوست]";
  }

  private static void appendSection(StringBuilder body, String title, List<EvidenceItem> values) {
    body.append("\n").append(title).append(" ( ").append(values.size()).append(" )\n");
    if (values.isEmpty()) {
      body.append("شاهدی پیدا نشد.\n");
    } else {
      for (EvidenceItem value : values.stream().limit(25).toList()) body.append("- ").append(format(value)).append("\n");
      if (values.size() > 25) body.append("... و ").append(values.size() - 25)
          .append(" مورد دیگر در پیوست کامل شواهد.\n");
    }
  }

  private static void appendAnalysis(StringBuilder body, EvidenceSnapshot snapshot) {
    String module = snapshot.traces().stream().map(EvidenceItem::operation)
        .filter(value -> value != null && !value.isBlank()).findFirst()
        .orElseGet(() -> snapshot.logs().stream().map(EvidenceItem::service)
            .filter(value -> value != null && !value.isBlank()).findFirst().orElse("نامشخص"));
    var error = snapshot.logs().stream().filter(item -> has(item.errorType()) || has(item.message()))
        .findFirst().orElse(null);
    String cause = "نامشخص؛ شواهد برای نتیجه‌گیری کافی نیست.";
    String reason = "نوع خطا یا الگوی تکرارپذیر قابل تأیید پیدا نشد.";
    if (error != null) {
      String observed = (error.errorType() + " " + error.message()).toLowerCase(Locale.ROOT);
      if (containsAny(observed, "sqlintegrityconstraintviolation", "constraintviolation", "unique", "duplicate", "تکراری", "یکتایی")) {
        cause = "نقض قید یکتایی یا دادهٔ تکراری محتمل است.";
        reason = "نوع خطا یا متن لاگ صریحاً به constraint، unique یا duplicate اشاره می‌کند.";
      } else if (containsAny(observed, "timeout", "timed out", "مهلت", "زمان‌بر")) {
        cause = "پایان مهلت ارتباط یا پردازش محتمل است.";
        reason = "نوع خطا یا متن لاگ صریحاً به timeout اشاره می‌کند؛ سرویس مقصد از این شواهد به‌تنهایی قطعی نیست.";
      } else if (has(error.errorType()) && has(error.stackTrace())) {
        cause = "خطا در اجرای کد ثبت شده؛ علت ریشه‌ای نامشخص است.";
        reason = "استثنا و stack trace موجودند، اما شاهدی برای نسبت‌دادن علت به وابستگی یا داده کافی نیست.";
      }
    }
    body.append("\nتحلیل شواهد\n")
        .append("ماژول/عملیات محتمل: ").append(module).append("\n")
        .append("خطای مشاهده‌شده: ").append(error == null ? "ثبت نشد" : shortValue(first(error.errorType(), error.message()), 500)).append("\n")
        .append("علت محتمل: ").append(cause).append("\n")
        .append("دلیل: ").append(reason).append("\n");
  }

  private static void appendTimeline(StringBuilder body, EvidenceSnapshot snapshot) {
    var events = new ArrayList<EvidenceItem>();
    events.addAll(snapshot.logs());
    events.addAll(snapshot.traces());
    events.removeIf(item -> !has(item.timestamp()));
    events.sort(Comparator.comparing(EvidenceItem::timestamp));
    body.append("\nترتیب رخدادها\n");
    if (events.isEmpty()) {
      body.append("زمان قابل ترتیب‌دهی پیدا نشد.\n");
      return;
    }
    for (EvidenceItem event : events.stream().limit(20).toList()) {
      body.append("- ").append(event.timestamp()).append(" | ")
          .append(first(event.operation(), event.service(), "نامشخص"));
      if (has(event.errorType())) body.append(" | ").append(event.errorType());
      if (has(event.message())) body.append(" | ").append(shortValue(event.message(), 300));
      body.append("\n");
    }
  }

  private static void appendMetricChanges(StringBuilder body, List<EvidenceItem> metrics) {
    body.append("\nتغییر متریک‌ها\n");
    var names = new TreeSet<String>();
    metrics.forEach(item -> names.addAll(item.metrics().keySet()));
    if (names.isEmpty()) {
      body.append("متریک قابل مقایسه پیدا نشد.\n");
      return;
    }
    for (String name : names) {
      var observations = metrics.stream().map(item -> item.metrics().get(name))
          .filter(CaptureJiraEvidence::has).toList();
      if (observations.size() < 2) {
        body.append("- ").append(name).append(": فقط یک مشاهده (")
            .append(observations.getFirst()).append("); روند قابل مقایسه نیست.\n");
        continue;
      }
      try {
        double first = Double.parseDouble(observations.getFirst());
        double last = Double.parseDouble(observations.getLast());
        String direction = last > first ? "افزایش" : last < first ? "کاهش" : "بدون تغییر";
        body.append("- ").append(name).append(": ").append(observations.getFirst())
            .append(" → ").append(observations.getLast()).append(" (مطلقاً ")
            .append(direction).append(", Δ=")
            .append(String.format(Locale.ROOT, "%.3f", last - first)).append(").\n");
      } catch (NumberFormatException invalid) {
        body.append("- ").append(name).append(": مقادیر قابل محاسبه نیستند؛ روند نامشخص.\n");
      }
    }
  }

  private static String format(EvidenceItem item) {
    var parts = new ArrayList<String>();
    add(parts, item.timestamp());
    add(parts, item.service());
    add(parts, item.environment());
    add(parts, item.level());
    add(parts, item.errorType());
    if (has(item.message())) add(parts, shortValue(item.message(), 500));
    add(parts, item.correlationId() == null ? "" : "correlation=" + item.correlationId());
    add(parts, item.operation());
    add(parts, item.durationMicros() == null ? "" : "durationMicros=" + item.durationMicros());
    add(parts, item.outcome());
    for (Map.Entry<String, String> metric : item.metrics().entrySet()) {
      add(parts, metric.getKey() + "=" + metric.getValue());
    }
    return String.join(" | ", parts);
  }

  private static String first(String first, String second) {
    return has(first) ? first : has(second) ? second : "نامشخص";
  }

  private static String first(String first, String second, String fallback) {
    return has(first) ? first : has(second) ? second : fallback;
  }

  private static void add(List<String> values, String value) {
    if (has(value)) values.add(value);
  }

  private static boolean containsAny(String value, String... patterns) {
    for (String pattern : patterns) if (value.contains(pattern)) return true;
    return false;
  }

  private static boolean has(String value) {
    return value != null && !value.isBlank();
  }

  private static boolean blank(String value) {
    return value == null || value.isBlank();
  }

  public record CaptureResult(String issueKey, String requestId, String traceId,
      String commentId, String comment, boolean alreadyPosted) {}
}
