package ir.riton.radpa.domain;

/** A persisted workflow state with explicit, idempotent transitions. */
public interface LifecycleState<S> {
  boolean canTransitionTo(S target);
}
