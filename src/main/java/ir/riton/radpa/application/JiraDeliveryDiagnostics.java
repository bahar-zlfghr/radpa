package ir.riton.radpa.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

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

  public static void report(Operation operation, RuntimeException failure) {
    int status =
        failure instanceof RestClientResponseException response
            ? response.getStatusCode().value()
            : failure instanceof ResponseStatusException response
                ? response.getStatusCode().value()
                : 0;
    String outcome = status >= 400 && status < 500 && status != 408 ? "REJECTED" : "UNKNOWN";
    // Do not pass the exception to the logger: upstream errors may embed credentials and source
    // text.
    log.warn(
        "jira_operation={} outcome={} http_status={} error_type={}",
        operation,
        outcome,
        status,
        failure.getClass().getSimpleName());
  }
}
