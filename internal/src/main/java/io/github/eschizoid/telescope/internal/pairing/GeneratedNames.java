package io.github.eschizoid.telescope.internal.pairing;

import java.util.List;
import java.util.Locale;

/**
 * The name of the class the processor generates for a mapper a field holds, one rule for the
 * processor that writes it and the runtime path that looks it up: the simple names of the declaring
 * class and of each class enclosing it, outermost first, and the field's name, joined by
 * underscores, in the declaring class's package, as {@code OrderMappers_ORDER_CHANGES}. Named after
 * the field rather than the pair it converts, two fields of one pair get two classes, and a stack
 * trace names the mapper itself.
 */
public final class GeneratedNames {

  private GeneratedNames() {}

  /** What the names are joined by. */
  public static final String JOIN = "_";

  /**
   * The simple name of the class generated for field {@code field} of the class whose simple name,
   * after those of the classes enclosing it, {@code declaring} lists, outermost first.
   */
  public static String simple(final List<String> declaring, final String field) {
    return String.join(JOIN, declaring) + JOIN + field;
  }

  /**
   * What two generated classes of package {@code pkg} must not share: their names ignoring case,
   * since a file system that ignores case holds one file for both, as fields {@code line} and
   * {@code LINE} of one class would give.
   */
  public static String clashKey(final String pkg, final String simple) {
    return ((pkg.isEmpty() ? "" : pkg + ".") + simple).toLowerCase(Locale.ROOT);
  }

  /**
   * How the name of a class generated for a pair below a chain names a side of the pair, whose
   * simple name and those of the classes around it {@code enclosing} lists, outermost first: by
   * its simple name, or joined by underscores, as {@code Order_Line}, for a nested class, so two
   * classes of one simple name nested in different classes name two pairs.
   */
  public static String typePart(final List<String> enclosing) {
    return String.join(JOIN, enclosing);
  }

  /** {@link #simple}, qualified by {@code pkg}, empty for the unnamed package. */
  public static String qualified(final String pkg, final List<String> declaring, final String field) {
    return (pkg.isEmpty() ? "" : pkg + ".") + simple(declaring, field);
  }
}
