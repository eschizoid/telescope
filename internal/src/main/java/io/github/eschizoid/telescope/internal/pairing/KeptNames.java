package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Which source properties left under their own name have nowhere to be written, decided once for
 * the runtime mapper and the processor.
 *
 * <p>A source property no word reads pairs with the target property of its own name. When a word
 * reading another source property writes that target, as {@code set(T::x).from(S::y)} does, the
 * kept property has no target left: a strict mapper refuses it by name, and a lenient one leaves it
 * unread. A kept property whose class has no member to write it is a getter the class derives,
 * which no direction writes, so it is not refused, as {@link Unpaired} does not refuse it.
 */
public final class KeptNames {

  private KeptNames() {}

  /**
   * The properties of {@code kept}, the source properties no word reads, whose same-named target is
   * in {@code written}, the target properties words reading other source properties write, in the
   * order {@code kept} gives them, leaving out each {@code unwritable} answers true for: one the
   * source class has no member to write.
   */
  public static List<String> taken(
    final Iterable<String> kept,
    final Set<String> written,
    final Predicate<String> unwritable
  ) {
    final var taken = new ArrayList<String>();
    if (written.isEmpty()) return taken;
    for (final var name : kept) {
      if (written.contains(name) && !unwritable.test(name)) taken.add(name);
    }
    return taken;
  }
}
