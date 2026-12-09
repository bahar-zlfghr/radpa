package ir.riton.radpa.application;

import ir.riton.radpa.domain.RadpaRole;
import ir.riton.radpa.domain.UserAccount;
import ir.riton.radpa.persistence.UserAccountRepository;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class UserAdminService {
  private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._@-]{3,160}");
  private final UserAccountRepository users;
  private final PasswordEncoder passwords;
  private final boolean localMode;
  private final List<DemoUser> demoUsers;

  public UserAdminService(
      UserAccountRepository users,
      PasswordEncoder passwords,
      @Value("${radpa.auth.mode:local}") String authMode,
      @Value("${radpa.auth.system-admin.username:sysadmin}") String adminUsername,
      @Value("${radpa.auth.system-admin.password:}") String adminPassword,
      @Value("${radpa.auth.operator.username:operator}") String operatorUsername,
      @Value("${radpa.auth.operator.password:}") String operatorPassword,
      @Value("${radpa.auth.knowledge-reviewer.username:reviewer}") String reviewerUsername,
      @Value("${radpa.auth.knowledge-reviewer.password:}") String reviewerPassword,
      @Value("${radpa.auth.jira-publisher.username:publisher}") String publisherUsername,
      @Value("${radpa.auth.jira-publisher.password:}") String publisherPassword) {
    this.users = users;
    this.passwords = passwords;
    localMode = !"oidc".equalsIgnoreCase(authMode);
    demoUsers = List.of(
        new DemoUser(adminUsername, adminPassword, RadpaRole.SYSTEM_ADMIN),
        new DemoUser(operatorUsername, operatorPassword, RadpaRole.OPERATOR),
        new DemoUser(reviewerUsername, reviewerPassword, RadpaRole.KNOWLEDGE_REVIEWER),
        new DemoUser(publisherUsername, publisherPassword, RadpaRole.JIRA_PUBLISHER));
  }

  @Transactional
  public void seedDemoUsers() {
    if (!localMode) return;
    for (DemoUser demo : demoUsers) {
      if (demo.password == null || demo.password.isBlank() || demo.password.length() > 1024) continue;
      validateUsername(demo.username);
      if (users.existsById(demo.username)) continue;
      long now = System.currentTimeMillis();
      users.save(new UserAccount(demo.username, passwords.encode(demo.password), demo.role,
          "system", now));
    }
  }

  @Transactional(readOnly = true)
  public List<UserView> list() {
    requireLocalMode();
    return users.findAll().stream()
        .sorted((a, b) -> a.username.compareToIgnoreCase(b.username))
        .map(UserView::from)
        .toList();
  }

  @Transactional
  public UserView create(String username, String password, RadpaRole role, String actor) {
    requireLocalMode();
    validateUsername(username);
    if (password == null || password.length() < 12
        || password.getBytes(StandardCharsets.UTF_8).length > 72)
      throw new IllegalArgumentException("رمز عبور باید دست‌کم ۱۲ نویسه و حداکثر ۷۲ بایت UTF-8 باشد.");
    if (role == null) throw new IllegalArgumentException("نقش را انتخاب کنید.");
    if (users.existsById(username))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "این نام کاربری قبلاً ثبت شده است.");
    long now = System.currentTimeMillis();
    return UserView.from(users.save(new UserAccount(
        username, passwords.encode(password), role, actor, now)));
  }

  @Transactional
  public UserView changeRole(String username, RadpaRole role, String actor) {
    requireLocalMode();
    if (role == null) throw new IllegalArgumentException("نقش را انتخاب کنید.");
    if (username.equals(actor))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "برای جلوگیری از قطع دسترسی، نقش حساب فعلی را نمی‌توان تغییر داد.");
    UserAccount user = users.findById(username)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "کاربر پیدا نشد."));
    if (user.role == RadpaRole.SYSTEM_ADMIN && role != RadpaRole.SYSTEM_ADMIN
        && users.findAllByRoleForUpdate(RadpaRole.SYSTEM_ADMIN).size() <= 1)
      throw new ResponseStatusException(HttpStatus.CONFLICT, "سامانه باید دست‌کم یک مدیر سیستم داشته باشد.");
    user.role = role;
    user.updatedBy = actor;
    user.updatedAt = System.currentTimeMillis();
    return UserView.from(user);
  }

  public boolean localMode() {
    return localMode;
  }

  private void requireLocalMode() {
    if (!localMode)
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "مدیریت کاربران در حالت ورود سازمانی از پنل هویت سازمان انجام می‌شود.");
  }

  private static void validateUsername(String username) {
    if (username == null || !USERNAME.matcher(username).matches())
      throw new IllegalArgumentException("نام کاربری باید ۳ تا ۱۶۰ نویسه باشد و فقط از حروف لاتین، عدد، نقطه، خط تیره، زیرخط یا @ استفاده کند.");
  }

  private record DemoUser(String username, String password, RadpaRole role) {}

  public record UserView(
      String username, String role, String createdBy, long createdAt, String updatedBy, long updatedAt) {
    static UserView from(UserAccount user) {
      return new UserView(user.username, user.role.name(), user.createdBy, user.createdAt,
          user.updatedBy, user.updatedAt);
    }
  }
}
