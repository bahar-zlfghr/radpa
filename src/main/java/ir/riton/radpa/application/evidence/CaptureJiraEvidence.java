package ir.riton.radpa.application.evidence;

import static ir.riton.radpa.application.evidence.EvidenceCapturePorts.*;

import ir.riton.radpa.ai.OpenAiPreparedClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
  private final OpenAiPreparedClient ai;
  private final long windowMinutes;
  private final int maxCommentChars;
  private final int maxAttachmentBytes;
  private final ObjectMapper objectMapper = new ObjectMapper();

  @Autowired
  public CaptureJiraEvidence(JiraGateway jira, EvidenceSource evidence, EvidenceState evidenceState,
      OpenAiPreparedClient ai,
      @Value("${radpa.elastic.window-minutes:5}") long windowMinutes,
      @Value("${radpa.jira.evidence-comment-max-chars:28000}") int maxCommentChars,
      @Value("${radpa.jira.evidence-max-attachment-bytes:52428800}") int maxAttachmentBytes) {
    this.jira = jira;
    this.evidence = evidence;
    this.evidenceState = evidenceState;
    this.ai = ai;
    this.windowMinutes = Math.max(1, Math.min(windowMinutes, 60));
    this.maxCommentChars = Math.max(1000, Math.min(maxCommentChars, 28000));
    this.maxAttachmentBytes = Math.max(1024, maxAttachmentBytes);
  }

  public CaptureJiraEvidence(JiraGateway jira, EvidenceSource evidence, EvidenceState evidenceState,
      long windowMinutes, int maxCommentChars) {
    this(jira, evidence, evidenceState, null, windowMinutes, maxCommentChars, 52428800);
  }

  public CaptureJiraEvidence(JiraGateway jira, EvidenceSource evidence, EvidenceState evidenceState,
      long windowMinutes, int maxCommentChars, int maxAttachmentBytes) {
    this(jira, evidence, evidenceState, null, windowMinutes, maxCommentChars, maxAttachmentBytes);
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

    var prepared = prepare(ticket);

    // R-06: refresh Jira and local state after remote reads and immediately before the write.
    var fresh = jira.read(issueKey, expectedIssueId);
    if (!ticket.equals(fresh)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,
          "تیکت Jira هنگام جست‌وجوی شواهد تغییر کرد؛ برای جلوگیری از ثبت شاهد قدیمی دوباره بررسی کنید.");
    }
    evidenceState.requireBeforeHumanWork(issueKey, fresh.jiraStatus());
    byte[] attachment = prepared.attachment();
    if (attachment.length > maxAttachmentBytes) {
      throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
          "بستهٔ شواهد از سقف پیوست تنظیم‌شده بیشتر است؛ هیچ چیزی در Jira ثبت نشد.");
    }
    var published = jira.addInternalEvidence(issueKey, ticket.serviceDeskId(), prepared.comment(),
        issueKey.toLowerCase(Locale.ROOT) + "-evidence.json", attachment);
    evidenceState.recordPublished(issueKey, published.id());
    return result(issueKey, ticket, published);
  }

  public record PreparedEvidence(String comment, byte[] attachment) {}

  public PreparedEvidence prepare(JiraTicket ticket) {
    var aiPlan = ai == null ? null : ai.preAnalyzeEvidence(ticket.description(), ticket.requestId(),
        ticket.traceId(), ticket.service(), ticket.environment(),
        ticket.occurredAt() == null ? null : ticket.occurredAt().toString());
    if (ticket.requestId() == null && ticket.traceId() == null
        && (blank(ticket.service()) || blank(ticket.environment()) || ticket.occurredAt() == null)) {
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
          "برای جست‌وجوی بدون شناسه، سرویس، محیط و زمان رخداد باید در شرح تیکت مشخص باشند.");
    }
    var criteria = new EvidenceCriteria(ticket.requestId(), ticket.traceId(), ticket.service(),
        ticket.environment(), ticket.occurredAt(), windowMinutes);
    var preAnalysis = preAnalysis(ticket, aiPlan);
    var snapshot = evidence.search(criteria);
    String body = render(ticket.marker(), snapshot, preAnalysis);

    return new PreparedEvidence(body, attachment(ticket, snapshot, preAnalysis));
  }

  private static CaptureResult result(String issueKey, JiraTicket ticket, PublishedComment comment) {
    return new CaptureResult(issueKey, ticket.requestId(), ticket.traceId(), comment.id(),
        comment.body(), comment.alreadyPosted());
  }

  private String render(String marker, EvidenceSnapshot snapshot, Map<String, Object> preAnalysis) {
    var body = new StringBuilder(marker).append("\n")
        .append("بازهٔ رخدادهای بازیابی‌شده: ").append(snapshot.from()).append(" تا ").append(snapshot.to()).append("\n")
        .append(snapshot.fallbackMatch()
            ? "تطبیق بر اساس سرویس، محیط و زمان انجام شد؛ شناسهٔ هم‌بستگی در تیکت نبود.\n"
            : "تطبیق بر اساس شناسهٔ هم‌بستگی انجام شد؛ برای بازیابی لاگ‌های باقی‌مانده در ایندکس محدودیت زمانی اعمال نشد.\n");
    body.append("لاگ‌های کامل در همین کامنت ثبت شده‌اند. پیش‌تحلیل، تریس‌ها و متریک‌ها در پیوست JSON هستند.\n");
    if (Boolean.TRUE.equals(preAnalysis.get("aiUsed"))) {
      body.append("پیش‌تحلیل هوش مصنوعی پیش از جست‌وجوی Kibana انجام شد.\n");
    } else {
      body.append("AI در دسترس نبود؛ جست‌وجو با استخراج قطعی فیلدهای تیکت انجام شد.\n");
    }
    appendFullLogs(body, snapshot.logs());
    if (snapshot.logs().isEmpty() && snapshot.traces().isEmpty() && snapshot.metrics().isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "برای این تیکت شاهد قابل ثبت پیدا نشد.");
    }
    if (body.length() > maxCommentChars) {
      throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
          "لاگ‌های کامل از سقف کامنت Jira بیشترند؛ برای جلوگیری از ثبت ناقص، هیچ کامنت یا پیوستی منتشر نشد.");
    }
    return body.toString();
  }

  private byte[] attachment(JiraTicket ticket, EvidenceSnapshot snapshot,
      Map<String, Object> preAnalysis) {
    try {
      var payload = Map.ofEntries(Map.entry("issueKey", ticket.issueKey()),
          Map.entry("requestId", value(ticket.requestId())), Map.entry("traceId", value(ticket.traceId())),
          Map.entry("service", value(ticket.service())), Map.entry("environment", value(ticket.environment())),
          Map.entry("windowFrom", snapshot.from().toString()), Map.entry("windowTo", snapshot.to().toString()),
          Map.entry("fallbackMatch", snapshot.fallbackMatch()), Map.entry("preAnalysis", preAnalysis),
          Map.entry("logs", rows(snapshot.logs())),
          Map.entry("traces", rows(snapshot.traces())), Map.entry("metrics", rows(snapshot.metrics())));
      return objectMapper.writeValueAsBytes(payload);
    } catch (JsonProcessingException failure) {
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
          "ساخت بستهٔ شواهد ناموفق بود؛ چیزی در Jira ثبت نشد.");
    }
  }

  private List<Map<String, Object>> rows(List<EvidenceItem> items) throws JsonProcessingException {
    var rows = new ArrayList<Map<String, Object>>();
    for (EvidenceItem item : items) rows.add(row(item));
    return List.copyOf(rows);
  }

  private Map<String, Object> row(EvidenceItem item) throws JsonProcessingException {
    return Map.ofEntries(Map.entry("timestamp", value(item.timestamp())),
        Map.entry("service", value(item.service())), Map.entry("environment", value(item.environment())),
        Map.entry("level", value(item.level())), Map.entry("errorType", value(item.errorType())),
        Map.entry("message", value(item.message())), Map.entry("stackTrace", value(item.stackTrace())),
        Map.entry("correlationId", value(item.correlationId())), Map.entry("operation", value(item.operation())),
        Map.entry("durationMicros", value(item.durationMicros())), Map.entry("outcome", value(item.outcome())),
        Map.entry("metrics", item.metrics()), Map.entry("rawSource", objectMapper.readTree(item.rawDocument())));
  }

  private Map<String, Object> preAnalysis(JiraTicket ticket, OpenAiPreparedClient.IncidentPlan aiPlan) {
    String mode = ticket.requestId() != null || ticket.traceId() != null ? "correlation_id"
        : ticket.service() != null && ticket.environment() != null && ticket.occurredAt() != null
            ? "service_time" : "insufficient_context";
    String identifierType = ticket.requestId() != null && ticket.traceId() != null ? "both"
        : ticket.requestId() != null ? "request_id" : ticket.traceId() != null ? "trace_id" : "none";
    String rationale = aiPlan == null
        ? "جست‌وجو فقط از فیلدهای صریح استخراج‌شده از Jira استفاده می‌کند."
        : aiPlan.rationale();
    return Map.of("aiUsed", aiPlan != null && aiPlan.aiUsed(),
        "aiStatus", aiPlan == null ? "not_available" : aiPlan.aiStatus(),
        "searchMode", aiPlan == null ? mode : aiPlan.searchMode(),
        "aiSuggestedSearchMode", aiPlan == null ? mode : aiPlan.aiSuggestedSearchMode(),
        "identifierType", aiPlan == null ? identifierType : aiPlan.identifierType(),
        "rationale", rationale);
  }

  private void appendFullLogs(StringBuilder body, List<EvidenceItem> logs) {
    body.append("\nلاگ‌ها (کامل؛ تعداد: ").append(logs.size()).append(")\n");
    if (logs.isEmpty()) {
      body.append("برای این تیکت لاگی پیدا نشد.\n");
      return;
    }
    try {
      int number = 0;
      for (EvidenceItem item : logs) {
        number++;
        body.append("\n--- لاگ ").append(number).append(" ---\n```json\n");
        String raw = item.rawDocument();
        if (raw == null || raw.isBlank()) raw = objectMapper.writeValueAsString(row(item));
        else raw = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(objectMapper.readTree(raw));
        body.append(raw).append("\n```\n");
      }
    } catch (JsonProcessingException failure) {
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
          "ساخت کامنت لاگ‌های کامل ناموفق بود؛ چیزی در Jira ثبت نشد.");
    }
  }

  private static String value(String value) { return value == null ? "" : value; }

  private static boolean blank(String value) {
    return value == null || value.isBlank();
  }

  public record CaptureResult(String issueKey, String requestId, String traceId,
      String commentId, String comment, boolean alreadyPosted) {}
}
