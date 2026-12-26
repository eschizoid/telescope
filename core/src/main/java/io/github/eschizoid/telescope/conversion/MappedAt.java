package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import java.io.Serial;

/**
 * <b>Codegen-support seam — NOT public API.</b> Where a mapper was when a step failed: added to the
 * failure as a suppressed exception with no stack of its own, so the failure keeps its type and its
 * message, which callers catch and read, and its stack trace shows the mapper and the property, as
 * {@code Suppressed: ...MappedAt: in Clinic.EVENT, set(CalendarEvent::start)}. A value a mapper
 * refuses already names its property and is left as it is.
 */
public final class MappedAt extends RuntimeException {

  @Serial
  private static final long serialVersionUID = 1L;

  private MappedAt(final String where) {
    super(where, null, false, false);
  }

  /**
   * {@code failure}, with {@code where}, as {@code in Clinic.EVENT, set(CalendarEvent::start)},
   * added as a suppressed exception, to be thrown again by the caller.
   */
  public static RuntimeException at(final RuntimeException failure, final String where) {
    return noted(failure, where);
  }

  /**
   * As {@link #at(RuntimeException, String)}, for a failure of any kind, a checked exception a step
   * throws without declaring it included.
   */
  public static <T extends Throwable> T noted(final T failure, final String where) {
    if (failure instanceof RefusedValueException || failure instanceof ValueRefused) return failure;
    // One exception thrown again and again, as a constant, carries each place once and few of them.
    var notes = 0;
    for (final var suppressed : failure.getSuppressed()) {
      if (!(suppressed instanceof MappedAt note)) continue;
      if (where.equals(note.getMessage())) return failure;
      notes++;
    }
    if (notes < MOST_NOTES) failure.addSuppressed(new MappedAt(where));
    return failure;
  }

  /** The most places one exception carries, so one thrown again and again does not grow. */
  private static final int MOST_NOTES = 4;
}
