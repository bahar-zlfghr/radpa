package ir.riton.radpa.web;

import ir.riton.radpa.application.RadpaService;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class RadpaController {
  private final RadpaService service;
  private final boolean demo;

  public RadpaController(RadpaService s, @Value("${radpa.demo-enabled:false}") boolean demo) {
    service = s;
    this.demo = demo;
  }

  public record NewTicket(
      @NotBlank @Size(max = 180) String title,
      @NotBlank @Size(max = 6000) String description,
      @NotBlank @Size(max = 100) String module,
      boolean urgent) {}

  public record Command(
      @NotNull @PositiveOrZero Long version,
      @Size(max = 6000) String text,
      @Size(max = 7) Map<String, @Size(max = 6000) String> fields,
      @Size(max = 4000) String cause,
      @Size(max = 6000) String solution,
      @Size(max = 7) List<String> requirements,
      String route) {}

  public record Configuration(@Min(1) @Max(10080) int waitMinutes) {}

  @GetMapping("/state")
  public RadpaService.State state() {
    return service.snapshot();
  }

  @GetMapping("/tickets/{id}/jira")
  public IntakeIssue jiraContent(@PathVariable String id) {
    var issue = service.jiraContent(id);
    if (issue == null)
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "این پرونده منبع جیرا ندارد.");
    return issue;
  }

  @GetMapping("/health")
  public Map<String, Object> health() {
    return Map.of("status", "UP", "java", Runtime.version().feature(), "storage", "JPA/SQLite");
  }

  @PostMapping("/tickets")
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String, Object> create(@Valid @RequestBody NewTicket body) {
    var id = service.create(body.title, body.description, body.module, body.urgent);
    return Map.of("id", id, "state", service.snapshot());
  }

  @PostMapping("/tickets/{id}/{action:analyze|start|handover|reply|resolve}")
  public RadpaService.State command(
      @PathVariable String id, @PathVariable String action, @Valid @RequestBody Command c, jakarta.servlet.http.HttpServletRequest request) {
    if (!Set.of("analyze", "start", "handover", "reply", "resolve").contains(action))
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "عملیات پیدا نشد.");
    service.command(
        id,
        c.version,
        action,
        c.text,
        c.fields,
        c.cause,
        c.solution,
        c.requirements == null ? List.of() : c.requirements,
        c.route == null ? "support" : c.route,
        "analyze".equals(action) ? service.jiraContent(id) : null,
        (String)request.getSession(false).getAttribute(SessionController.USERNAME));
    return service.snapshot();
  }

  @PutMapping("/settings")
  public RadpaService.State settings(@Valid @RequestBody Configuration c) {
    service.configure(c.waitMinutes);
    return service.snapshot();
  }

  @PostMapping("/demo/advance")
  public RadpaService.State advance() {
    requireDemo();
    service.advance();
    return service.snapshot();
  }

  @PostMapping("/demo/reset")
  public RadpaService.State reset() {
    requireDemo();
    service.reset();
    return service.snapshot();
  }

  private void requireDemo() {
    if (!demo) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "ابزار نمونه غیرفعال است.");
  }
}
