package ir.riton.radpa.application;

import ir.riton.radpa.configuration.JiraProcessingProperties;
import ir.riton.radpa.persistence.ProcessingHealthRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProcessingHealth {
  private final ProcessingHealthRepository repository;
  private final JiraProcessingProperties settings;
  private final JiraAutomation automation;

  public ProcessingHealth(
      ProcessingHealthRepository repository,
      JiraProcessingProperties settings,
      JiraAutomation automation) {
    this.repository = repository;
    this.settings = settings;
    this.automation = automation;
  }

  public record Snapshot(
      long checkedAt,
      boolean intakeEnabled,
      boolean webhookEnabled,
      String automationState,
      List<ProcessingHealthRepository.Checkpoint> checkpoints,
      ProcessingHealthRepository.Backlog backlog) {}

  @Transactional(readOnly = true)
  public Snapshot snapshot() {
    return new Snapshot(
        System.currentTimeMillis(),
        settings.intakeEnabled(),
        settings.webhookEnabled(),
        automation.readiness(),
        repository.checkpoints(),
        repository.backlog());
  }
}
