package ir.riton.radpa.application.port;

import ir.riton.radpa.domain.DeliveryResult;
import java.util.function.Supplier;

/** Executes only the remote write, never the surrounding database updates or receipt claim. */
public interface DeliveryExecutor {
  <T> DeliveryResult<T> execute(String receiptId, Supplier<T> remoteWrite);
}
