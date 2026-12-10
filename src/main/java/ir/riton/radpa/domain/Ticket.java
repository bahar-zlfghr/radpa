package ir.riton.radpa.domain;

import static ir.riton.radpa.domain.Model.*;

import com.fasterxml.jackson.annotation.JsonIgnore;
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

  @JsonIgnore
  @Column(name = "jira_issue_id", unique = true, length = 32)
  public String jiraIssueId;

  @JsonIgnore
  @Column(name = "jira_comment_id", length = 32)
  public String jiraLogCommentId;

  @JsonIgnore
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "jira_reply_ids")
  public Set<String> jiraReplyIds = new LinkedHashSet<>();

  @JsonIgnore
  @Column(name = "jira_content_hash", length = 64)
  public String jiraContentHash;

  @Transient public String jiraTitle;
  @Transient @JsonIgnore public String jiraDescription;

  public boolean isJira() {
    return jiraIssueId != null;
  }

  String analysisTitle() {
    return jiraTitle == null ? title : jiraTitle;
  }

  String analysisDescription() {
    return jiraDescription == null ? description : jiraDescription;
  }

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

  @Column(name="handled_by",length=255)
  public String handledBy;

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
