package ir.riton.radpa.domain;

/**
 * Names preserve the existing REST/SQL contract. Unknown writes stay in flight until reconciled.
 */
public enum RecurringProposalState implements LifecycleState<RecurringProposalState> {
  NEW,
  REJECTED,
  CREATING,
  CREATED,
  DISMISSED;

  public boolean canTransitionTo(RecurringProposalState target) {
    if (target == null) return false;
    if (this == target) return true;
    return switch (this) {
      case NEW -> target == CREATING || target == CREATED || target == DISMISSED;
      case REJECTED -> target == CREATING || target == CREATED || target == DISMISSED;
      case CREATING -> target == CREATED || target == REJECTED;
      case CREATED -> false;
      case DISMISSED -> false;
    };
  }
}
