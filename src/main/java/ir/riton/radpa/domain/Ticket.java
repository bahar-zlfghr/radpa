package ir.riton.radpa.domain;

import static ir.riton.radpa.domain.Model.*;

import jakarta.persistence.*;
import java.util.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "tickets")
public class Ticket {
  @Id public String id;
  @Version public long version;

  @Column(name = "ticket_key", nullable = false, unique = true, length = 64)
  public String key;

  @Column(length = 32, unique = true)
  public String jiraIssueId;

  public Long jiraUpdatedAt;
  public boolean jiraUnavailable;

  @Column(length = 24)
  public String jiraStatusCategory;

  @Column(length = 100)
  public String jiraStatusName;

  @Column(length = 80)
  public String jiraReviewedVersion;

  public boolean jiraCommentAttempted;

  @Column(length = 32)
  public String jiraCommentId;

  @Column(nullable = false, length = 180)
  public String title;

  @Column(nullable = false, length = 10000)
  public String description;

  @Column(nullable = false, length = 100)
  public String module;

  public boolean urgent;

  @Column(nullable = false, length = 24)
  public String phase;

  @Column(nullable = false, length = 24)
  public String queue;

  public boolean humanStarted;
  public boolean followupClosed;

  @JdbcTypeCode(SqlTypes.JSON)
  public Map<String, String> fields = new LinkedHashMap<>();

  @JdbcTypeCode(SqlTypes.JSON)
  public List<Comment> comments = new ArrayList<>();

  @JdbcTypeCode(SqlTypes.JSON)
  public List<Event> events = new ArrayList<>();

  @JdbcTypeCode(SqlTypes.JSON)
  public List<Evidence> evidence = new ArrayList<>();

  @JdbcTypeCode(SqlTypes.JSON)
  public List<Suggestion> suggestions = new ArrayList<>();

  @JdbcTypeCode(SqlTypes.JSON)
  public List<String> missing = new ArrayList<>();

  @JdbcTypeCode(SqlTypes.JSON)
  public List<String> requested = new ArrayList<>();

  public Long waitingSince;
  public Long deadline;
  public long createdAt;

  @Column(length = 1000)
  public String routeSuggestion;

  public Ticket() {}

  public static Ticket create(
      String title, String description, String module, boolean urgent, long at) {
    var t = new Ticket();
    t.id = Model.id();
    t.key = "DEMO-" + t.id.substring(0, 8).toUpperCase(Locale.ROOT);
    t.title = title.trim();
    t.description = description.trim();
    t.module = module;
    t.urgent = urgent;
    t.phase = urgent ? "support" : "new";
    t.queue = urgent ? "support" : "inbox";
    t.createdAt = at;
    return t;
  }

  public void audit(String text, long at, String kind) {
    events.add(new Event(Model.id(), text, at, kind));
  }
}
