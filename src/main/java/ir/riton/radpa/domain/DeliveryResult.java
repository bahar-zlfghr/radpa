package ir.riton.radpa.domain;

import java.util.Objects;

/**
 * Unknown is deliberately distinct from a definite rejection: only reconciliation may resolve it.
 */
public sealed interface DeliveryResult<T> {
  record Confirmed<T>(T value) implements DeliveryResult<T> {
    public Confirmed {
      Objects.requireNonNull(value);
    }
  }

  enum Code {
    INVALID_INPUT,
    ACCESS_DENIED,
    NOT_FOUND,
    RATE_LIMITED,
    REMOTE_REJECTED
  }

  record Rejected<T>(Code code, boolean retryable) implements DeliveryResult<T> {
    public Rejected {
      Objects.requireNonNull(code);
    }
  }

  record Unknown<T>(String receiptId) implements DeliveryResult<T> {
    public Unknown {
      if (receiptId == null || receiptId.isBlank())
        throw new IllegalArgumentException("Receipt is required");
    }
  }
}
