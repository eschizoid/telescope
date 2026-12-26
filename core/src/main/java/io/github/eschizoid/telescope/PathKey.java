package io.github.eschizoid.telescope;

import java.util.Objects;

/**
 * The key a generated class tracks its objects under on an active path: the class it converts from
 * and the class it converts into. Codegen support, not for hand-written call sites.
 *
 * <p>A generated class's {@code forward} keys the path by identity, so on a path the class started
 * itself each class has a set of its own. A runtime mapper that hands a generated class its own
 * path reads the key by its two classes instead, so the generated class and the mapper find the
 * same objects for the same pair and cut a cycle through the generated class at the same reference.
 *
 * @param from the class the objects are converted from, as the generated class declares it
 * @param into the class the objects are converted into
 */
public record PathKey(Class<?> from, Class<?> into) {
  /** Checks both classes. */
  public PathKey {
    Objects.requireNonNull(from, "from");
    Objects.requireNonNull(into, "into");
  }
}
