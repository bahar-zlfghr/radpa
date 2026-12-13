package ir.riton.radpa.application;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Stable operations known to this release; roles may only select from this catalog. */
public final class PermissionCatalog {
  private PermissionCatalog() {}

  public static final Map<String, String> LABELS =
      Map.of(
          "USERS_MANAGE",
          "مدیریت کاربران",
          "ROLES_MANAGE",
          "مدیریت نقش‌ها",
          "TICKETS_READ",
          "مشاهدهٔ تیکت‌ها",
          "TICKETS_WRITE",
          "رسیدگی به تیکت‌ها",
          "KNOWLEDGE_REVIEW",
          "بازبینی دانش",
          "EVALUATIONS_MANAGE",
          "ارزیابی‌ها",
          "JIRA_READ",
          "مشاهدهٔ Jira",
          "JIRA_PUBLISH",
          "ثبت شواهد در Jira",
          "SETTINGS_MANAGE",
          "تنظیمات سامانه",
          "PROCESSING_READ",
          "مشاهدهٔ سلامت پردازش");

  public static List<PermissionView> list() {
    return LABELS.entrySet().stream()
        .sorted(Map.Entry.comparingByKey())
        .map(e -> new PermissionView(e.getKey(), e.getValue()))
        .toList();
  }

  public static boolean valid(Set<String> permissions) {
    return permissions != null && LABELS.keySet().containsAll(permissions);
  }

  public static boolean publicEndpoint(String path, String method) {
    return method.equals("GET")
            && Set.of("/api/health", "/api/version", "/api/session/status").contains(path)
        || method.equals("POST")
            && Set.of("/api/session/login", "/api/session/logout").contains(path);
  }

  public static boolean needsJiraAccess(String path) {
    return jiraReviewEndpoint(path)
        || path.startsWith("/api/jira-email/")
        || path.startsWith("/api/jira-desk/")
        || path.startsWith("/api/jira-assistance/")
        || path.startsWith("/api/jira-closure");
  }

  public static String required(String path, String method) {
    if (path.equals("/api/processing/health") && method.equals("GET")) return "PROCESSING_READ";
    if (path.equals("/api/admin/permissions") && method.equals("GET")) return "ROLES_MANAGE";
    if (path.equals("/api/admin/roles") && Set.of("GET", "POST").contains(method))
      return "ROLES_MANAGE";
    if (path.matches("/api/admin/roles/[^/]+") && method.equals("PUT")) return "ROLES_MANAGE";
    if (path.equals("/api/admin/users") && Set.of("GET", "POST").contains(method))
      return "USERS_MANAGE";
    if (path.matches("/api/admin/users/[^/]+/(role|roles)") && method.equals("PUT"))
      return "USERS_MANAGE";
    if (path.equals("/api/state") && method.equals("GET")) return "TICKETS_READ";
    if (path.matches("/api/tickets/[^/]+/jira") && method.equals("GET")) return "TICKETS_READ";
    if (jiraReviewMethod(path, method)) return "TICKETS_WRITE";
    if (path.equals("/api/jira-closure/template") && method.equals("PUT"))
      return "KNOWLEDGE_REVIEW";
    if (Set.of("/api/jira-closure", "/api/jira-closure/template", "/api/jira-closure/pending")
            .contains(path)
        && method.equals("GET")) return "JIRA_READ";
    if (path.matches("/api/jira-closure/[^/]+/(claim|submit|publish)") && method.equals("POST")
        || path.matches("/api/jira-closure/[^/]+/draft") && method.equals("PUT"))
      return "TICKETS_WRITE";
    if (path.matches("/api/jira-assistance/training-evidence/[^/]+") && method.equals("GET"))
      return "KNOWLEDGE_REVIEW";
    if (path.matches("/api/jira-assistance/recurring/[^/]+/evidence") && method.equals("GET"))
      return "JIRA_READ";
    if (path.equals("/api/jira-assistance/training-rules") && method.equals("POST")
        || path.matches("/api/jira-assistance/training-rules/[^/]+/revoke")
            && method.equals("POST")) return "KNOWLEDGE_REVIEW";
    if (path.matches("/api/jira-assistance/(training|training-rules)") && method.equals("GET"))
      return "JIRA_READ";
    if (path.matches("/api/jira-assistance/training/(evaluate|[^/]+/(approve|dismiss|reconcile))")
        && method.equals("POST")) return "TICKETS_WRITE";
    if (path.matches("/api/jira-assistance/(settings|recurring)") && method.equals("GET"))
      return "JIRA_READ";
    if (path.equals("/api/jira-assistance/settings") && method.equals("PUT")
        || path.matches("/api/jira-assistance/recurring/(scan|[^/]+/(approve|dismiss))")
            && method.equals("POST")) return "TICKETS_WRITE";
    if (path.equals("/api/jira-desk/preferences") && Set.of("GET", "PUT").contains(method))
      return "JIRA_READ";
    if (path.equals("/api/jira-email/deliveries") && method.equals("GET")
        || path.matches("/api/jira-email/deliveries/[^/]+/reconcile") && method.equals("POST"))
      return "TICKETS_READ";
    if (path.equals("/api/jira-email/settings") && Set.of("GET", "PUT").contains(method))
      return "TICKETS_READ";
    if (path.equals("/api/tickets") && method.equals("POST")) return "TICKETS_WRITE";
    if (path.matches("/api/tickets/[^/]+/(analyze|start|handover|reply|resolve)")
        && method.equals("POST")) return "TICKETS_WRITE";
    if (path.matches("/api/knowledge/[^/]+/(review|revoke)") && method.equals("POST"))
      return "KNOWLEDGE_REVIEW";
    if (path.equals("/api/evaluations") && Set.of("GET", "POST").contains(method))
      return "EVALUATIONS_MANAGE";
    if ((path.equals("/api/integrations/jira/status")
            || path.matches("/api/integrations/jira/issues(?:/[^/]+)?")
            || Set.of("/api/integrations/jira/desk", "/api/integrations/jira/desk/options")
                .contains(path))
        && method.equals("GET")) return "JIRA_READ";
    if ((Set.of("/api/integrations/jira/log-comment", "/api/integrations/jira/evidence-preview")
                .contains(path)
            || path.matches("/api/tickets/[^/]+/jira-log"))
        && method.equals("POST")) return "JIRA_PUBLISH";
    if ((path.equals("/api/settings") && method.equals("PUT"))
        || (path.matches("/api/demo/(advance|reset)") && method.equals("POST"))
        || (path.equals("/api/ai/status") && method.equals("GET"))
        || (path.equals("/api/ai/demo") && method.equals("POST"))) return "SETTINGS_MANAGE";
    return null;
  }

  public static boolean jiraReviewEndpoint(String path) {
    return jiraReviewMethod(path, "GET")
        || jiraReviewMethod(path, "POST")
        || jiraReviewMethod(path, "PUT");
  }

  public static boolean jiraReviewMethod(String path, String method) {
    return path.matches("/api/tickets/[^/]+/jira-review/customer-message/reconcile")
            && method.equals("POST")
        || path.equals("/api/jira-review/session") && method.equals("GET")
        || path.equals("/api/jira-review/message-settings") && Set.of("GET", "PUT").contains(method)
        || path.matches("/api/jira-review/features/[^/]+") && method.equals("POST")
        || path.matches("/api/tickets/[^/]+/jira-review") && method.equals("POST")
        || path.matches("/api/tickets/[^/]+/jira-review/customer-message")
            && Set.of("GET", "POST").contains(method);
  }

  public record PermissionView(String key, String label) {}
}
