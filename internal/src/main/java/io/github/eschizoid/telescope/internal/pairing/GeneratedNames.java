package io.github.eschizoid.telescope.internal.pairing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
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
    return fitted(String.join(JOIN, declaring) + JOIN + field);
  }

  /**
   * The longest simple name a generated class takes, its provider's suffix and the file's after it.
   */
  static final int LONGEST = 200;

  /**
   * {@code simple} where it fits a file name with room for what follows it, else its first part and
   * a hash of all of it, the same in every build, so a long name still names one class.
   */
  public static String fitted(final String simple) {
    if (simple.length() <= LONGEST) return simple;
    try {
      final var hash = MessageDigest.getInstance("SHA-256").digest(simple.getBytes(StandardCharsets.UTF_8));
      return simple.substring(0, LONGEST - 17) + JOIN + HexFormat.of().formatHex(hash, 0, 8);
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is required of every Java platform", e);
    }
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
   * simple name and those of the classes around it {@code enclosing} lists, outermost first: by its
   * simple name, or joined by underscores, as {@code Order_Line}, for a nested class, so two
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
