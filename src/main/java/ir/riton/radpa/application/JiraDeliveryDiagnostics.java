package ir.riton.radpa.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Operational diagnostics without exception messages, response bodies, credentials or ticket data.
 */
public final class JiraDeliveryDiagnostics {
  public enum Operation {
    IMPROVEMENT_CREATE,
    IMPROVEMENT_INTERNAL_NOTE,
    LINK_CREATE,
    TRAINING_PUBLIC_MESSAGE,
    CLOSURE_INTERNAL_NOTE
  }

  private static final Logger log = LoggerFactory.getLogger(JiraDeliveryDiagnostics.class);

  private JiraDeliveryDiagnostics() {}

  public static void report(Operation operation, ir.riton.radpa.domain.DeliveryResult<?> result) {
    String outcome =
        result instanceof ir.riton.radpa.domain.DeliveryResult.Rejected<?> ? "REJECTED" : "UNKNOWN";
    String code =
        result instanceof ir.riton.radpa.domain.DeliveryResult.Rejected<?> rejected
            ? rejected.code().name()
            : "UNCONFIRMED";
    log.warn("jira_operation={} outcome={} error_code={}", operation, outcome, code);
  }
}
