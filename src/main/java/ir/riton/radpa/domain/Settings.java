package ir.riton.radpa.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "radpa_settings")
public class Settings {
  @Id public int id = 1;
  public int waitMinutes = 30;
  public long timeOffset = 0;

  public Settings() {}
}
