package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.Problem;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.internal.pairing.Columns;
import java.util.ArrayList;
import java.util.List;

/**
 * The text of a trace, made of the fields {@link Explaining#fields} gives: a first line saying
 * what came of the value, a blank line, then a row for each field, laid out by {@link Columns}.
 */
final class TracePrinting {

  private TracePrinting() {}

  /**
   * The trace of {@code label}, a mapper of {@code source} to {@code target}, which refused {@code
   * problems} and saw {@code fields}; coloured where {@code colour}.
   */
  static String text(
    final String label,
    final Class<?> source,
    final Class<?> target,
    final List<Problem> problems,
    final List<Explaining.Field> fields,
    final boolean colour
  ) {
    if (fields.isEmpty()) return label + " was handed null, and gives null";
    var filled = 0;
    var empty = 0;
    String failed = null;
    for (final var field : fields) {
      switch (field.mark()) {
        case FILLED -> filled++;
        case EMPTY -> empty++;
        case FAILED -> failed = failed != null ? failed : field.reason();
        case NONE -> {
          // A cut says how much it left out, and counts as neither.
        }
      }
    }
    final String first;
    if (!problems.isEmpty()) first =
      label + " cannot map this " + source.getSimpleName() + " (" + new RefusedValueException(problems).getMessage() + ")";
    else if (failed != null) first = label + " cannot map this " + source.getSimpleName() + " (" + failed + ")";
    else first =
      label +
      " mapped " +
      article(source.getSimpleName()) +
      " to " +
      article(target.getSimpleName()) +
      ": " +
      filled +
      " filled" +
      (empty > 0 ? ", " + empty + " left empty" : "");
    final var rows = new ArrayList<Columns.Row>(fields.size());
    for (final var field : fields) rows.add(row(field));
    return first + "\n\n" + String.join("\n", Columns.lay(rows, 4, colour));
  }

  /** The row of {@code field}: its path, its value or the source value that failed, and how. */
  private static Columns.Row row(final Explaining.Field field) {
    final var head = field.head() == null ? "" : field.head();
    final var how = switch (field.mark()) {
      case FAILED -> join(head, field.reason());
      case EMPTY -> field.source() != null
        ? join(head, field.source() + " was null")
        : join(field.comes() != null && field.comes().kind() == Explaining.Kind.LEFT_EMPTY ? "" : head, "left empty");
      case FILLED -> field.source() != null ? join(head, field.source() + " was null") : head;
      case NONE -> head;
    };
    final var value = switch (field.mark()) {
      case FAILED -> field.source() == null ? "" : field.source();
      case FILLED, NONE -> field.value();
      case EMPTY -> "";
    };
    return new Columns.Row(field.mark(), List.of(field.path(), value, how), field.mark() == Columns.Mark.FILLED ? 1 : 2);
  }

  /** {@code head} and {@code note}, a comma between them where both say something. */
  private static String join(final String head, final String note) {
    return head.isEmpty() ? note : head + ", " + note;
  }

  /** {@code name} after {@code a} or {@code an}, as its first letter is said. */
  private static String article(final String name) {
    return ("AEIO".indexOf(Character.toUpperCase(name.charAt(0))) >= 0 ? "an " : "a ") + name;
  }
}
