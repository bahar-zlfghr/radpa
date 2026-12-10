package ir.riton.radpa.domain;

import jakarta.persistence.*;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "radpa_roles")
public class AccessRole {
  @Id
  @Column(length = 80)
  public String id;

  @Column(nullable = false, length = 160)
  public String name;

  @ElementCollection(fetch = FetchType.EAGER)
  @CollectionTable(name = "radpa_role_permissions", joinColumns = @JoinColumn(name = "role_id"))
  @Column(name = "permission_key", nullable = false, length = 80)
  public Set<String> permissions = new HashSet<>();

  protected AccessRole() {}

  public AccessRole(String id, String name, Set<String> permissions) {
    this.id = id;
    this.name = name;
    this.permissions = new HashSet<>(permissions);
  }
}
