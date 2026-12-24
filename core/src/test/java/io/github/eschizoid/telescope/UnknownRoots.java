package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.BridgeFn;

/**
 * A path whose root class is unknown: a bridge records no root class and no steps, so a mapper row
 * through a path started here can only check what each write returns.
 */
final class UnknownRoots {

  private UnknownRoots() {}

  static <T> Telescope<T, T> unknown() {
    return Telescope.bridge(
      new BridgeFn<T, T>() {
        @Override
        public T forward(final T source) {
          return source;
        }

        @Override
        public T backward(final T target) {
          return target;
        }
      }
    );
  }
}
