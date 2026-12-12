package ir.riton.radpa.application;

import static ir.riton.radpa.application.JiraDeliveryDiagnostics.Operation.*;
import static org.assertj.core.api.Assertions.*;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

class JiraDeliveryDiagnosticsTest {
  @Test
  void diagnosticsKeepStatusAndErrorTypeWithoutLeakingRemoteMessagesOrStackTraces() {
    var logger = (Logger) LoggerFactory.getLogger(JiraDeliveryDiagnostics.class);
    var capture = new ListAppender<ILoggingEvent>();
    capture.start();
    logger.addAppender(capture);
    var executor = new ir.riton.radpa.integration.delivery.HttpDeliveryExecutor();
    try {
      JiraDeliveryDiagnostics.report(
          IMPROVEMENT_CREATE,
          executor.execute(
              "receipt",
              () -> {
                throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "secret-token customer-data");
              }));
      JiraDeliveryDiagnostics.report(
          LINK_CREATE,
          executor.execute(
              "receipt",
              () -> {
                throw new RestClientException("password=synthetic customer-data");
              }));
      JiraDeliveryDiagnostics.report(
          TRAINING_PUBLIC_MESSAGE,
          executor.execute(
              "receipt",
              () -> {
                throw new ResponseStatusException(HttpStatus.REQUEST_TIMEOUT, "uncertain-secret");
              }));
      assertThat(capture.list).hasSize(3);
      assertThat(capture.list.get(0).getFormattedMessage())
          .contains("REJECTED", "error_code=ACCESS_DENIED");
      assertThat(capture.list.get(1).getFormattedMessage())
          .contains("UNKNOWN", "error_code=UNCONFIRMED");
      assertThat(capture.list.get(2).getFormattedMessage())
          .contains("UNKNOWN", "error_code=UNCONFIRMED");
      for (var entry : capture.list) {
        assertThat(entry.getFormattedMessage())
            .doesNotContain("secret", "password", "customer-data");
        assertThat(entry.getThrowableProxy()).isNull();
      }
    } finally {
      logger.detachAppender(capture);
      capture.stop();
    }
  }
}
