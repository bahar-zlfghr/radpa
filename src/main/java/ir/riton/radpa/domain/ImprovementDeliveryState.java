package ir.riton.radpa.domain;

/**
 * Names preserve the existing REST/SQL contract. Unknown writes stay in flight until reconciled.
 */
public enum ImprovementDeliveryState implements LifecycleState<ImprovementDeliveryState> {
  CREATING,
  REJECTED,
  CREATED;

  public boolean canTransitionTo(ImprovementDeliveryState target) {
    if (target == null) return false;
    if (this == target) return true;
    return switch (this) {
      case CREATING -> target == CREATED || target == REJECTED;
      case REJECTED -> target == CREATING || target == CREATED;
      case CREATED -> false;
    };
  }
}
