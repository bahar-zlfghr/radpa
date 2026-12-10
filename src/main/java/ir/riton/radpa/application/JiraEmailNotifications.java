package ir.riton.radpa.application;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraEmail;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public final class JiraEmailNotifications {
  private static final Logger LOG = LoggerFactory.getLogger(JiraEmailNotifications.class);
  private static final Pattern VARIABLE = Pattern.compile("\\{(key|url|priority|type|product|project|customers)\\}");
  private final JdbcTemplate db;
  private final ObjectMapper json;
  private final RbacService rbac;
  private final JavaMailSender mail;
  private final String sender;

  public JiraEmailNotifications(JdbcTemplate db, ObjectMapper json, RbacService rbac,
      ObjectProvider<JavaMailSender> mail, @Value("${radpa.jira.notifications.from:}") String sender,
      @Value("${spring.mail.host:}") String host) {
    this.db = db;
    this.json = json;
    this.rbac = rbac;
    this.sender = sender.strip();
    this.mail = !host.isBlank() && validAddress(this.sender) ? mail.getIfAvailable() : null;
  }

  public boolean configured() {
    return mail != null;
  }

  public Preferences preferences(String username) {
    return db.query("SELECT preferences FROM jira_email_preferences WHERE username = ?",
        (row, index) -> parse(row.getString(1)), username).stream().findFirst()
        .orElseGet(() -> new Preferences(false, "", jiraEmail("defaultSubject"), jiraEmail("defaultBody"),
            new Filters("", "", "", "", "")));
  }

  public Preferences save(String username, Preferences input) {
    if (input == null || input.filters() == null) throw invalid("invalidPreferences");
    String email = input.email() == null ? "" : input.email().strip();
    if (email.isEmpty() ? input.enabled() : !validAddress(email)) throw invalid("invalidEmail");
    String subject = requiredText(input.subject(), 180);
    String body = requiredText(input.body(), 4000);
    if (subject.contains("\n") || subject.contains("\r")) throw invalid("invalidPreferences");
    var filters = input.filters();
    var clean = new Preferences(input.enabled(), email, subject, body, new Filters(
        option(filters.priority()), option(filters.type()), option(filters.product()),
        option(filters.project()), option(filters.customers())));
    db.update("""
        INSERT INTO jira_email_preferences (username, enabled, configured_at, preferences) VALUES (?, ?, ?, ?)
        ON CONFLICT (username) DO UPDATE SET enabled = excluded.enabled, configured_at = excluded.configured_at,
          preferences = excluded.preferences
        """, username, clean.enabled(), System.currentTimeMillis(), serialize(clean));
    return clean;
  }

  List<Subscription> subscriptions() {
    if (!configured()) return List.of();
    return db.query("SELECT username, configured_at, preferences FROM jira_email_preferences WHERE enabled = TRUE",
        (row, index) -> new Subscription(row.getString(1), row.getLong(2), parse(row.getString(3))))
        .stream().filter(subscription -> canReadJira(subscription.username())).toList();
  }

  void enqueue(IntakeIssue issue, List<Subscription> subscriptions) {
    if (issue.closed() || issue.browseUrl() == null) return;
    var summary = issue.summary();
    for (var subscription : subscriptions) {
      var preferences = subscription.preferences();
      var filters = preferences.filters();
      if (issue.createdAt().toEpochMilli() < subscription.configuredAt()
          || !matches(filters.priority(), summary.priority()) || !matches(filters.type(), summary.type())
          || !matches(filters.product(), summary.product()) || !matches(filters.project(), summary.project())
          || !matches(filters.customers(), summary.customers())) continue;
      var values = Map.of("key", summary.key(), "url", issue.browseUrl().toString(), "priority", summary.priority(),
          "type", summary.type(), "product", summary.product(), "project", summary.project(),
          "customers", summary.customers());
      var subject = expand(preferences.subject(), values).replaceAll("[\\r\\n]+", " ");
      var body = expand(preferences.body(), values);
      db.update("""
          INSERT INTO jira_email_outbox (username, issue_id, configured_at, recipient, subject, body, delivery_status)
          VALUES (?, ?, ?, ?, ?, ?, 'PENDING') ON CONFLICT (username, issue_id) DO NOTHING
          """, subscription.username(), issue.id(), subscription.configuredAt(), preferences.email(), subject, body);
    }
  }

  @Scheduled(fixedDelayString = "${radpa.jira.notifications.delay-ms:10000}")
  public void deliver() {
    if (!configured()) return;
    var pending = db.query("""
        SELECT username, issue_id, configured_at, recipient, subject, body FROM jira_email_outbox
        WHERE delivery_status = 'PENDING' ORDER BY configured_at, username, issue_id LIMIT 25
        """, (row, index) -> new Delivery(row.getString(1), row.getString(2), row.getLong(3),
        row.getString(4), row.getString(5), row.getString(6)));
    for (var delivery : pending) {
      if (!canReadJira(delivery.username()) || !claim(delivery)) {
        update(delivery, "PENDING", "SKIPPED");
        continue;
      }
      var message = new SimpleMailMessage();
      message.setFrom(sender);
      message.setTo(delivery.recipient());
      message.setSubject(delivery.subject());
      message.setText(delivery.body());
      try {
        mail.send(message);
      } catch (MailException failure) {
        // A transport failure can occur after acceptance by SMTP. Automatic resends can duplicate email.
        update(delivery, "SENDING", "FAILED");
        LOG.warn("Jira email notification delivery failed ({}).", failure.getClass().getSimpleName());
        continue;
      }
      update(delivery, "SENDING", "SENT");
    }
  }

  private boolean claim(Delivery delivery) {
    return db.update("""
        UPDATE jira_email_outbox SET delivery_status = 'SENDING', attempted_at = ?
        WHERE username = ? AND issue_id = ? AND delivery_status = 'PENDING'
          AND EXISTS (SELECT 1 FROM jira_email_preferences
              WHERE username = ? AND configured_at = ? AND enabled = TRUE)
        """, System.currentTimeMillis(), delivery.username(), delivery.issueId(), delivery.username(), delivery.configuredAt()) == 1;
  }

  private int update(Delivery delivery, String previous, String status) {
    return db.update("""
        UPDATE jira_email_outbox SET delivery_status = ?
        WHERE username = ? AND issue_id = ? AND delivery_status = ?
        """, status, delivery.username(), delivery.issueId(), previous);
  }

  private boolean canReadJira(String username) {
    var user = rbac.snapshot(username);
    return user != null && user.permissions().containsAll(List.of("JIRA_READ", "TICKETS_READ"));
  }

  private static boolean matches(String filter, String actual) {
    return filter.isBlank() || filter.equalsIgnoreCase(actual)
        || Arrays.stream(actual.split("،")).map(String::strip).anyMatch(filter::equalsIgnoreCase);
  }

  private static String expand(String template, Map<String, String> values) {
    return VARIABLE.matcher(template).replaceAll((MatchResult match) -> Matcher.quoteReplacement(values.get(match.group(1))));
  }

  private static boolean validAddress(String text) {
    if (text.isEmpty() || text.length() > 254 || text.contains("\r") || text.contains("\n")) return false;
    try {
      var address = new InternetAddress(text, true);
      address.validate();
      return !address.isGroup() && text.equals(address.getAddress());
    } catch (AddressException invalid) {
      return false;
    }
  }

  private static String option(String text) {
    if (text == null) return "";
    if (text.length() > 255) throw invalid("invalidPreferences");
    return text.strip();
  }

  public List<DeliveryView> deliveries(String username) {
    return db.query("SELECT issue_id,recipient,subject,delivery_status FROM jira_email_outbox WHERE username=? "
        + "ORDER BY configured_at DESC,issue_id LIMIT 100",(row,index)->new DeliveryView(row.getString(1),
        row.getString(2),row.getString(3),row.getString(4)),username);
  }

  public void reconcile(String username,String issueId,boolean sent) {
    int changed=db.update("""
        UPDATE jira_email_outbox SET delivery_status=?,reconciled_by=?,reconciled_at=?
        WHERE username=? AND issue_id=? AND delivery_status IN ('FAILED','SENDING')
          AND (attempted_at IS NULL OR attempted_at < ?)
        """,sent ? "CONFIRMED_SENT" : "ABANDONED",username,System.currentTimeMillis(),username,
        issueId,System.currentTimeMillis()-60_000);
    if (changed!=1) throw invalid("invalidPreferences");
  }

  public record DeliveryView(String issueId,String recipient,String subject,String status) {}

  private static String requiredText(String text, int limit) {
    if (text == null || text.isBlank() || text.length() > limit) throw invalid("invalidPreferences");
    var placeholders=Pattern.compile("\\{[^{}]+}").matcher(text);
    while (placeholders.find()) if (!VARIABLE.matcher(placeholders.group()).matches()) throw invalid("invalidPreferences");
    return text.strip();
  }

  private static ResponseStatusException invalid(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, jiraEmail(message));
  }

  private Preferences parse(String value) {
    try {
      return json.readValue(value, Preferences.class);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Invalid Jira email preferences.", e);
    }
  }

  private String serialize(Preferences preferences) {
    try {
      return json.writeValueAsString(preferences);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Could not encode Jira email preferences.", e);
    }
  }

  public record Preferences(boolean enabled, String email, String subject, String body, Filters filters) {}
  public record Filters(String priority, String type, String product, String project, String customers) {}
  record Subscription(String username, long configuredAt, Preferences preferences) {}
  private record Delivery(String username, String issueId, long configuredAt, String recipient, String subject, String body) {}
}
