package ir.riton.radpa.domain;

/** Closure lifecycle; names are also the stable REST/SQL representation. */
public enum ClosureReviewState {
  PENDING,
  DRAFT,
  SUBMITTED,
  PUBLISHING,
  PUBLISHED,
  REOPENED;

  public boolean editable() {
    return this == PENDING || this == DRAFT;
  }

  public boolean canTransitionTo(ClosureReviewState target) {
    if (target == null) return false;
    return switch (this) {
      case PENDING, DRAFT -> target == DRAFT || target == SUBMITTED || target == REOPENED;
      case SUBMITTED -> target == PUBLISHING;
      case PUBLISHING -> target == SUBMITTED || target == PUBLISHED;
      case PUBLISHED, REOPENED -> false;
    };
  }
}
