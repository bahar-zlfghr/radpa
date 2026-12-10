package ir.riton.radpa.domain;

import jakarta.persistence.*;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "radpa_users")
public class UserAccount {
  @Id
  @Column(length = 160)
  public String username;

  @Column(name = "password_hash", nullable = false, length = 100)
  public String passwordHash;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 40)
  public RadpaRole role;

  @ManyToMany(fetch = FetchType.EAGER)
  @JoinTable(name = "radpa_user_roles",
      joinColumns = @JoinColumn(name = "username"),
      inverseJoinColumns = @JoinColumn(name = "role_id"))
  public Set<AccessRole> roles = new HashSet<>();

  @Column(name = "display_name", length = 160)
  public String displayName;

  @Column(name = "created_by", nullable = false, length = 160)
  public String createdBy;

  @Column(name = "created_at", nullable = false)
  public long createdAt;

  @Column(name = "updated_by", nullable = false, length = 160)
  public String updatedBy;

  @Column(name = "updated_at", nullable = false)
  public long updatedAt;

  protected UserAccount() {}

  public UserAccount(String username, String passwordHash, RadpaRole role, String actor, long at) {
    this.username = username;
    this.passwordHash = passwordHash;
    this.role = role;
    createdBy = actor;
    createdAt = at;
    updatedBy = actor;
    updatedAt = at;
  }
}
