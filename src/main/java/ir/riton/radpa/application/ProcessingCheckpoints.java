package ir.riton.radpa.application;

import ir.riton.radpa.persistence.ProcessingHealthRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

@Component
public final class ProcessingCheckpoints {
  public enum Processor {
    JIRA_INTAKE,
    JIRA_WEBHOOK
  }

  private final ProcessingHealthRepository repository;

  public ProcessingCheckpoints(ProcessingHealthRepository repository) {
    this.repository = repository;
  }

  public void completed(Processor processor, boolean success) {
    try {
      repository.completed(processor.name(), success, System.currentTimeMillis());
    } catch (DataAccessException unavailable) {
      // Telemetry failure must not turn a successful remote write into a processing retry.
      org.slf4j.LoggerFactory.getLogger(getClass()).warn("Processing checkpoint unavailable");
    }
  }
}
