package ir.riton.radpa.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.configuration.JiraProcessingProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Authenticates raw webhook bytes, then stores only a content hash and issue reference. */
@Service
public final class JiraEventInbox {
  private final JdbcTemplate db;
  private final ObjectMapper json;
  private final String secret;
  private final boolean enabled;

  public JiraEventInbox(JdbcTemplate db, ObjectMapper json, JiraProcessingProperties settings) {
    this.db = db;
    this.json = json;
    this.secret = settings.webhookSecret();
    this.enabled = settings.webhookEnabled();
  }

  public boolean configured() {
    return enabled && secret.length() >= 32;
  }

  public boolean accept(byte[] body, String signature) {
    if (!configured()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    if (body.length > 1_048_576) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      var expected = mac.doFinal(body);
      if (signature == null
          || !signature.matches("sha256=[a-fA-F0-9]{64}")
          || !MessageDigest.isEqual(expected, HexFormat.of().parseHex(signature.substring(7))))
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
      var event = json.readTree(body);
      String kind = event.path("webhookEvent").asText();
      if (!List.of(
              "jira:issue_created",
              "jira:issue_updated",
              "comment_created",
              "comment_updated",
              "comment_deleted")
          .contains(kind))
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "رویداد پشتیبانی نمی‌شود.");
      String key = event.path("issue").path("key").asText();
      if (!key.matches("[A-Z][A-Z0-9_]{0,62}-[0-9]{1,20}"))
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "کلید تیکت معتبر نیست.");
      String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
      long now = System.currentTimeMillis();
      return db.update(
              """
              INSERT INTO jira_event_inbox(event_hash,issue_key,state,available_at,received_at)
              VALUES (?,?,'PENDING',?,?) ON CONFLICT(event_hash) DO NOTHING
              """,
              hash,
              key,
              now,
              now)
          == 1;
    } catch (ResponseStatusException failure) {
      throw failure;
    } catch (Exception failure) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "رویداد معتبر نیست.");
    }
  }

  public List<Event> due() {
    return db.query(
        "SELECT event_hash, issue_key, attempts FROM jira_event_inbox WHERE state IN"
            + " ('PENDING','PROCESSING') AND available_at <= ? ORDER BY received_at LIMIT 25",
        (row, index) -> new Event(row.getString(1), row.getString(2), row.getInt(3)),
        System.currentTimeMillis());
  }

  public String claim(Event event) {
    String token = UUID.randomUUID().toString();
    long now = System.currentTimeMillis();
    return db.update(
                "UPDATE jira_event_inbox SET"
                    + " state='PROCESSING',lease_token=?,available_at=?,attempts=attempts+1 WHERE"
                    + " event_hash=? AND state IN ('PENDING','PROCESSING') AND available_at<=?",
                token,
                now + 300_000,
                event.hash(),
                now)
            == 1
        ? token
        : null;
  }

  public void finish(Event event, String token, boolean success) {
    long backoff = Math.min(300_000L, 5000L * (1L << Math.min(event.attempts(), 6)));
    db.update(
        "UPDATE jira_event_inbox SET state=?,available_at=?,lease_token=NULL WHERE event_hash=? AND"
            + " lease_token=?",
        success ? "COMPLETE" : "PENDING",
        System.currentTimeMillis() + backoff,
        event.hash(),
        token);
  }

  public record Event(String hash, String key, int attempts) {}
}
