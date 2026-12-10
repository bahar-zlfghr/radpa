package ir.riton.radpa.application;

import ir.riton.radpa.domain.AccessRole;
import ir.riton.radpa.domain.RadpaRole;
import ir.riton.radpa.domain.UserAccount;
import ir.riton.radpa.persistence.AccessRoleRepository;
import ir.riton.radpa.persistence.UserAccountRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RbacService {
  private static final Pattern ROLE_ID = Pattern.compile("[A-Z][A-Z0-9_]{2,79}");
  private final AccessRoleRepository roles;
  private final UserAccountRepository users;
  private final JdbcTemplate jdbc;

  public RbacService(AccessRoleRepository roles, UserAccountRepository users, JdbcTemplate jdbc) {
    this.roles = roles;
    this.users = users;
    this.jdbc = jdbc;
  }

  @Transactional(readOnly = true)
  public Snapshot snapshot(String username) {
    UserAccount user = username == null ? null : users.findById(username).orElse(null);
    if (user == null) return null;
    List<String> assigned = user.roles.stream().map(role -> role.id).sorted().toList();
    Set<String> effective = new HashSet<>();
    user.roles.forEach(role -> effective.addAll(role.permissions));
    return new Snapshot(assigned, effective.stream().sorted().toList(),
        user.displayName == null ? user.username : user.displayName);
  }

  @Transactional(readOnly = true)
  public List<RoleView> listRoles() {
    return roles.findAll().stream().map(RoleView::from)
        .sorted((a, b) -> a.id().compareTo(b.id())).toList();
  }

  @Transactional
  public RoleView createRole(String id, String name, Set<String> permissions, String actor) {
    validateRole(id, name, permissions);
    if (roles.existsById(id)) throw conflict("این شناسهٔ نقش قبلاً وجود دارد.");
    try {
      var created = roles.saveAndFlush(new AccessRole(id, name.trim(), permissions));
      audit(actor, "ROLE_CREATED", id);
      return RoleView.from(created);
    } catch (DataIntegrityViolationException duplicate) {
      throw conflict("این شناسهٔ نقش قبلاً وجود دارد.");
    }
  }

  @Transactional
  public RoleView updateRole(String id, String name, Set<String> permissions, String actor) {
    validateRole(id, name, permissions);
    if (id.equals(RadpaRole.SYSTEM_ADMIN.name()))
      throw conflict("مجوزهای نقش مدیر سیستم قابل تغییر نیستند.");
    AccessRole role = roles.findById(id)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "نقش پیدا نشد."));
    role.name = name.trim();
    role.permissions.clear();
    role.permissions.addAll(permissions);
    roles.flush();
    audit(actor, "ROLE_UPDATED", id);
    return RoleView.from(role);
  }

  @Transactional
  public UserAccount assign(String username, Collection<String> roleIds, String actor) {
    if (roleIds == null || roleIds.isEmpty()) throw badRequest("هر کاربر باید دست‌کم یک نقش داشته باشد.");
    Set<String> unique = new HashSet<>(roleIds);
    if (unique.contains(null) || unique.size() != roleIds.size())
      throw badRequest("شناسه‌های نقش باید یکتا و معتبر باشند.");
    UserAccount user = users.findById(username)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "کاربر پیدا نشد."));
    List<AccessRole> selected = roles.findAllById(unique);
    if (selected.size() != unique.size()) throw badRequest("یک یا چند نقش پیدا نشد.");
    boolean wasAdmin = user.roles.stream().anyMatch(r -> r.id.equals(RadpaRole.SYSTEM_ADMIN.name()));
    boolean staysAdmin = unique.contains(RadpaRole.SYSTEM_ADMIN.name());
    if (wasAdmin && !staysAdmin && users.findAll().stream()
        .filter(u -> u.roles.stream().anyMatch(r -> r.id.equals(RadpaRole.SYSTEM_ADMIN.name())))
        .count() <= 1) throw conflict("سامانه باید دست‌کم یک مدیر سیستم داشته باشد.");
    user.roles.clear();
    user.roles.addAll(selected);
    user.role = selected.stream().map(r -> {
      try { return RadpaRole.valueOf(r.id); } catch (IllegalArgumentException ex) { return null; }
    }).filter(r -> r != null).findFirst().orElse(RadpaRole.OPERATOR);
    user.updatedBy = actor;
    user.updatedAt = System.currentTimeMillis();
    users.saveAndFlush(user);
    audit(actor, "USER_ROLES_ASSIGNED", username);
    return user;
  }

  @Transactional
  public void attachInitialRole(UserAccount user, String roleId) {
    AccessRole role = roles.findById(roleId)
        .orElseThrow(() -> new IllegalStateException("نقش اولیه پیدا نشد: " + roleId));
    user.roles.add(role);
    users.saveAndFlush(user);
  }

  /** OIDC authenticates identity; Radpa stores subsequent role assignments. */
  @Transactional
  public void provisionOidc(String username, String displayName, Collection<String> initialRoles) {
    if (username == null || username.isBlank() || username.length() > 160)
      throw badRequest("شناسهٔ حساب سازمانی معتبر نیست.");
    if (users.existsById(username)) return;
    if (initialRoles == null || initialRoles.isEmpty()) throw badRequest("نقش سازمانی پیدا نشد.");
    List<AccessRole> selected = roles.findAllById(initialRoles);
    if (selected.size() != new HashSet<>(initialRoles).size())
      throw badRequest("نقش سازمانی پیدا نشد.");
    long now = System.currentTimeMillis();
    UserAccount user = new UserAccount(username, "!oidc-only", RadpaRole.valueOf(initialRoles.iterator().next()), "oidc", now);
    user.displayName = displayName == null || displayName.isBlank() ? username : displayName.substring(0, Math.min(160, displayName.length()));
    user.roles.addAll(selected);
    users.saveAndFlush(user);
    audit("oidc", "USER_PROVISIONED", username);
  }

  private void audit(String actor, String action, String target) {
    jdbc.update("INSERT INTO radpa_access_audit(actor,action,target,at_ms) VALUES (?,?,?,?)",
        actor == null ? "unknown" : actor, action, target, System.currentTimeMillis());
  }

  private static void validateRole(String id, String name, Set<String> permissions) {
    if (id == null || !ROLE_ID.matcher(id).matches())
      throw badRequest("شناسهٔ نقش باید ۳ تا ۸۰ نویسهٔ لاتین بزرگ، عدد یا زیرخط باشد.");
    if (name == null || name.isBlank() || name.length() > 160)
      throw badRequest("نام نقش معتبر نیست.");
    if (!PermissionCatalog.valid(permissions))
      throw badRequest("یک یا چند مجوز ناشناخته است.");
  }

  private static ResponseStatusException badRequest(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }

  private static ResponseStatusException conflict(String message) {
    return new ResponseStatusException(HttpStatus.CONFLICT, message);
  }

  public record Snapshot(List<String> roles, List<String> permissions, String displayName) {
    public String primaryRole() {
      return roles.contains("SYSTEM_ADMIN") ? "SYSTEM_ADMIN" : roles.isEmpty() ? "" : roles.getFirst();
    }
  }

  public record RoleView(String id, String name, List<String> permissions) {
    static RoleView from(AccessRole role) {
      return new RoleView(role.id, role.name, role.permissions.stream().sorted().toList());
    }
  }
}
