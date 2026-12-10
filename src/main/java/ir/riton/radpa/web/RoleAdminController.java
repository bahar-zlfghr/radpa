package ir.riton.radpa.web;

import ir.riton.radpa.application.PermissionCatalog;
import ir.riton.radpa.application.RbacService;
import ir.riton.radpa.application.RbacService.RoleView;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
public class RoleAdminController {
  private final RbacService service;

  public RoleAdminController(RbacService service) { this.service = service; }

  @GetMapping("/permissions")
  List<PermissionCatalog.PermissionView> permissions() { return PermissionCatalog.list(); }

  @GetMapping("/roles")
  List<RoleView> roles() { return service.listRoles(); }

  @PostMapping("/roles")
  RoleView create(@RequestBody RoleRequest request, HttpSession session) {
    return service.createRole(request.id(), request.name(), request.permissions(), actor(session));
  }

  @PutMapping("/roles/{id}")
  RoleView update(@PathVariable String id, @RequestBody RoleRequest request, HttpSession session) {
    return service.updateRole(id, request.name(), request.permissions(), actor(session));
  }

  private static String actor(HttpSession session) {
    Object username = session.getAttribute(SessionController.USERNAME);
    return username instanceof String value ? value : "unknown";
  }

  record RoleRequest(String id, String name, Set<String> permissions) {}
}
