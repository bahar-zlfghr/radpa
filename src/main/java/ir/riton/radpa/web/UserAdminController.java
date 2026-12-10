package ir.riton.radpa.web;

import ir.riton.radpa.application.UserAdminService;
import ir.riton.radpa.application.UserAdminService.UserView;
import ir.riton.radpa.domain.RadpaRole;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/users")
public class UserAdminController {
  private final UserAdminService service;

  public UserAdminController(UserAdminService service) {
    this.service = service;
  }

  @GetMapping
  List<UserView> list() {
    return service.list();
  }

  @PostMapping
  UserView create(@RequestBody CreateUser request, HttpSession session) {
    if (request.roles() != null)
      return service.create(request.username(), request.password(), request.roles(), actor(session));
    return service.create(request.username(), request.password(), request.role(), actor(session));
  }

  @PutMapping("/{username}/role")
  UserView changeRole(@PathVariable String username, @RequestBody ChangeRole request, HttpSession session) {
    return service.changeRole(username, request.role(), actor(session));
  }

  @PutMapping("/{username}/roles")
  UserView assignRoles(@PathVariable String username, @RequestBody ChangeRoles request, HttpSession session) {
    return service.assignRoles(username, request.roles(), actor(session));
  }

  private static String actor(HttpSession session) {
    Object username = session.getAttribute(SessionController.USERNAME);
    return username instanceof String value ? value : "unknown";
  }

  record CreateUser(String username, String password, RadpaRole role, List<String> roles) {}
  record ChangeRole(RadpaRole role) {}
  record ChangeRoles(List<String> roles) {}
}
