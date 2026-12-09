package ir.riton.radpa.web;

import ir.riton.radpa.application.RadpaService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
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

  @GetMapping("/health")
  public Map<String, Object> health() {
    return Map.of("status", "UP", "java", Runtime.version().feature(), "storage", "JPA/H2");
  }

  @PostMapping("/tickets")
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String, Object> create(@Valid @RequestBody NewTicket body) {
    var id = service.create(body.title, body.description, body.module, body.urgent);
    return Map.of("id", id, "state", service.snapshot());
  }

  @PostMapping("/tickets/{id}/{action}")
  public RadpaService.State command(
      @PathVariable String id, @PathVariable String action, @Valid @RequestBody Command c) {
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
        c.route == null ? "support" : c.route);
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

  @PostMapping(value = "/knowledge/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Map<String, Object> importHtml(@RequestParam("file") MultipartFile file)
      throws IOException {
    if (file.isEmpty() || file.getSize() > 65_000_000)
      throw new IllegalArgumentException("اندازه فایل نامعتبر است.");
    var name = Objects.toString(file.getOriginalFilename(), "").toLowerCase(Locale.ROOT);
    if (!name.endsWith(".html") && !name.endsWith(".htm"))
      throw new IllegalArgumentException("فایل HTML خروجی Jira را انتخاب کنید.");
    int count = service.importHtml(new String(file.getBytes(), StandardCharsets.UTF_8));
    return Map.of("count", count, "state", service.snapshot());
  }

  private void requireDemo() {
    if (!demo) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "ابزار نمونه غیرفعال است.");
  }
}
