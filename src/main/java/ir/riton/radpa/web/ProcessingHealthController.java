package ir.riton.radpa.web;

import ir.riton.radpa.application.ProcessingHealth;
import org.springframework.web.bind.annotation.*;

@RestController
public final class ProcessingHealthController {
  private final ProcessingHealth health;

  public ProcessingHealthController(ProcessingHealth health) {
    this.health = health;
  }

  @GetMapping("/api/processing/health")
  public ProcessingHealth.Snapshot health() {
    return health.snapshot();
  }
}
