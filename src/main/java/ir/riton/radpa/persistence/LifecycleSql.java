package ir.riton.radpa.persistence;

import ir.riton.radpa.domain.LifecycleState;
import java.util.Arrays;
import java.util.stream.Collectors;

/** SQL literals come exclusively from enum constants, never external state strings. */
final class LifecycleSql {
  private LifecycleSql() {}

  static <S extends Enum<S> & LifecycleState<S>> String sources(S target) {
    return sources(target, true);
  }

  static <S extends Enum<S> & LifecycleState<S>> String sources(S target, boolean includeSame) {
    return Arrays.stream(target.getDeclaringClass().getEnumConstants())
        .filter(from -> from.canTransitionTo(target) && (includeSame || from != target))
        .map(state -> "'" + state.name() + "'")
        .collect(Collectors.joining(","));
  }
}
