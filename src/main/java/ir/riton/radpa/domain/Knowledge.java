package ir.riton.radpa.domain;

import jakarta.persistence.*;
import java.util.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "knowledge")
public class Knowledge {
  @Id public String id;
  @Version public long version;

  @Column(length = 36)
  public String originId;

  @Column(length = 200)
  public String reviewer;

  public Long reviewedAt;

  @Column(length = 2000)
  public String applicability;

  @JdbcTypeCode(SqlTypes.JSON)
  public List<String> matchTerms = new ArrayList<>();

  @JdbcTypeCode(SqlTypes.JSON)
  public Map<String, String> fieldEvidence = new LinkedHashMap<>();

  @Column(nullable = false, length = 1000)
  public String title;

  @Column(length = 10000)
  public String problem;

  @Column(length = 100)
  public String module;

  @Column(length = 6000)
  public String cause;

  @Column(length = 10000)
  public String solution;

  @Column(length = 100)
  public String route;

  public boolean verified;
  public boolean synthetic;

  @Column(length = 1000)
  public String source;

  @Column(length = 10000)
  public String sourceQuote;

  @Column(unique = true, length = 255)
  public String sourceKey;

  @JdbcTypeCode(SqlTypes.JSON)
  public List<String> requirements = new ArrayList<>();

  public long createdAt;

  public Knowledge() {}
}
