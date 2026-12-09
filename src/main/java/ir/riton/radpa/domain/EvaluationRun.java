package ir.riton.radpa.domain;

import jakarta.persistence.*;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "evaluations")
public class EvaluationRun {
  @Id public String id;

  @Column(nullable = false, length = 200)
  public String label;

  public long createdAt;

  @Column(nullable = false, length = 64)
  public String knowledgeFingerprint;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false)
  public Map<String, Object> report;

  public EvaluationRun() {}
}
