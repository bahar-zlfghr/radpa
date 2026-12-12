package ir.riton.radpa.integration.delivery;

import static org.assertj.core.api.Assertions.*;

import ir.riton.radpa.domain.DeliveryResult.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

class HttpDeliveryExecutorTest {
  private final HttpDeliveryExecutor executor = new HttpDeliveryExecutor();

  @Test
  void confirmedValuesAndDefiniteRejectionsAreDistinctFromAmbiguousWrites() {
    assertThat(executor.execute("receipt", () -> "DEV-1")).isEqualTo(new Confirmed<>("DEV-1"));
    assertThat(
            executor.execute(
                "receipt",
                () -> {
                  throw new ResponseStatusException(HttpStatus.FORBIDDEN, "private");
                }))
        .isEqualTo(new Rejected<>(Code.ACCESS_DENIED, false));
    assertThat(
            executor.execute(
                "receipt",
                () -> {
                  throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
                }))
        .isEqualTo(new Rejected<>(Code.RATE_LIMITED, true));
    for (HttpStatus status :
        new HttpStatus[] {
          HttpStatus.REQUEST_TIMEOUT, HttpStatus.BAD_GATEWAY, HttpStatus.INTERNAL_SERVER_ERROR
        })
      assertThat(
              executor.execute(
                  "receipt",
                  () -> {
                    throw new ResponseStatusException(status, "private");
                  }))
          .isEqualTo(new Unknown<>("receipt"));
  }

  @Test
  void nullAndUnclassifiedExceptionsCannotAuthorizeRetry() {
    assertThat(executor.execute("receipt", () -> null)).isEqualTo(new Unknown<>("receipt"));
    assertThat(
            executor.execute(
                "receipt",
                () -> {
                  throw new RestClientException("secret");
                }))
        .isEqualTo(new Unknown<>("receipt"));
    // A parse/validation exception can also happen AFTER a successful remote write.
    assertThat(
            executor.execute(
                "receipt",
                () -> {
                  throw new IllegalArgumentException("secret");
                }))
        .isEqualTo(new Unknown<>("receipt"));
  }

  @Test
  void missingReceiptIsRejectedBeforeTheActionRuns() {
    var called = new AtomicBoolean();
    assertThatThrownBy(
            () ->
                executor.execute(
                    "",
                    () -> {
                      called.set(true);
                      return true;
                    }))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(called).isFalse();
  }
}
