package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.Reflective;
import io.github.eschizoid.telescope.internal.optics.Lens;
import io.github.eschizoid.telescope.internal.pairing.BeanWriteStrategy;
import java.lang.reflect.Modifier;

/**
 * Where a chain's word writes its value into a target built through its setters: the one property
 * its path names, written in place through that property's setter once the target is built.
 */
final class PathWrites {

  private PathWrites() {}

  /**
   * The one property {@code path} names on its root, or null when it steps through more than one,
   * or through anything but a property ({@link Telescope#stepsThroughProperties}).
   */
  static String property(final Telescope<?, ?> path) {
    if (!path.stepsThroughProperties() || path.hops.size() != 1) return null;
    final var hop = path.hops.getFirst();
    return hop.segment() instanceof Lens<?, ?> ? hop.component() : null;
  }

  /**
   * Whether a {@code cls} that {@code refl} builds is a bean built through its setters, into which
   * a word writes its property in place, through its setter, once it is built.
   */
  static boolean inPlace(final Class<?> cls, final Reflective refl) {
    if (cls.isRecord() || cls.isInterface() || Modifier.isAbstract(cls.getModifiers())) return false;
    final var writer = refl.writerFor(cls);
    return writer != null && Beans.strategyOf(writer) == BeanWriteStrategy.SETTERS;
  }
}
