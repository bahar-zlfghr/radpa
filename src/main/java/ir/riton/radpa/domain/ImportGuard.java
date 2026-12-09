package ir.riton.radpa.domain;

import jakarta.persistence.*;

/** Serializes history imports and resets without blocking ticket deadlines. */
@Entity
@Table(name = "import_guard")
public class ImportGuard {
  @Id public int id;

  public ImportGuard() {}
}
