package ir.riton.radpa.domain;

/**
 * Names preserve the existing REST/SQL contract. Unknown writes stay in flight until reconciled.
 */
public enum TrainingSuggestionState implements LifecycleState<TrainingSuggestionState> {
  NEW,
  REJECTED,
  POSTING,
  SENT,
  RECORDED,
  DISMISSED;

  public boolean canTransitionTo(TrainingSuggestionState target) {
    if (target == null) return false;
    if (this == target) return true;
    return switch (this) {
      case NEW ->
          target == RECORDED
              || target == POSTING
              || target == SENT
              || target == REJECTED
              || target == DISMISSED;
      case REJECTED ->
          target == RECORDED || target == POSTING || target == SENT || target == DISMISSED;
      case POSTING -> target == SENT || target == REJECTED;
      case SENT -> false;
      case RECORDED -> false;
      case DISMISSED -> false;
    };
  }
}
