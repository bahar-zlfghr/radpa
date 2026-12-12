package ir.riton.radpa.domain;

/**
 * Names preserve the existing REST/SQL contract. Unknown writes stay in flight until reconciled.
 */
public enum TrainingDeliveryState implements LifecycleState<TrainingDeliveryState> {
  POSTING,
  REJECTED,
  SENT;

  public boolean canTransitionTo(TrainingDeliveryState target) {
    if (target == null) return false;
    if (this == target) return true;
    return switch (this) {
      case POSTING -> target == SENT || target == REJECTED;
      case REJECTED -> target == POSTING;
      case SENT -> false;
    };
  }
}
