package ir.riton.radpa.integration.delivery;

import ir.riton.radpa.application.port.DeliveryExecutor;
import ir.riton.radpa.domain.DeliveryResult;
import ir.riton.radpa.domain.DeliveryResult.*;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

/** HTTP exception semantics stop at this boundary; raw failures never enter a persisted result. */
@Component
public final class HttpDeliveryExecutor implements DeliveryExecutor {
  @Override
  public <T> DeliveryResult<T> execute(String receiptId, Supplier<T> remoteWrite) {
    if (receiptId == null || receiptId.isBlank())
      throw new IllegalArgumentException("Receipt is required");
    try {
      T value = remoteWrite.get();
      return value == null ? new Unknown<>(receiptId) : new Confirmed<>(value);
    } catch (RestClientResponseException failure) {
      return classify(receiptId, failure.getStatusCode().value());
    } catch (ResponseStatusException failure) {
      return classify(receiptId, failure.getStatusCode().value());
    } catch (RuntimeException uncertain) {
      return new Unknown<>(receiptId);
    }
  }

  private <T> DeliveryResult<T> classify(String receiptId, int status) {
    if (status < 400 || status >= 500 || status == 408) return new Unknown<>(receiptId);
    Code code =
        switch (status) {
          case 401, 403 -> Code.ACCESS_DENIED;
          case 404 -> Code.NOT_FOUND;
          case 429 -> Code.RATE_LIMITED;
          default -> Code.REMOTE_REJECTED;
        };
    return new Rejected<>(code, status == 429);
  }
}
