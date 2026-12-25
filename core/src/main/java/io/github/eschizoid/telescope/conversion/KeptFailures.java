package io.github.eschizoid.telescope.conversion;

import java.io.Serial;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;

/**
 * <b>Module-internal seam — NOT public API.</b> What {@code check}, {@code update} and {@code
 * replace} keep of a failure that is not thrown: one that came after a value was refused, which a
 * refusal carries as a suppressed exception, and one taken for a refused value, which is logged
 * once. Both keep the failure's class, its stack and the notes saying where the mapper was, and
 * never its message, which may repeat the value that was sent.
 */
public final class KeptFailures {

  private KeptFailures() {}

  // Telescope's mappers log through loggers under this name, as ADR-0014 has it.
  private static final Logger LOGGER = System.getLogger("io.github.eschizoid.telescope.mapper.refused");

  /**
   * {@code failure}, met at {@code place} after a value was refused, as a refusal keeps it: its
   * class and stack, and where the mapper was. It is logged once at {@code WARNING}, the same way,
   * since a bug may hide behind a refusal whichever way the result is then used.
   */
  public static RuntimeException kept(final RuntimeException failure, final String place) {
    final var kept = failure instanceof Unvalued unvalued ? unvalued : new Unvalued(failure);
    if (kept.logged) return kept;
    kept.logged = true;
    if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(
      Level.WARNING,
      "a " +
        kept.of.getClass().getName() +
        " was met after a value was refused" +
        (place == null ? "" : " at " + place),
      kept
    );
    return kept;
  }

  /** {@code failure} as {@link #kept} keeps it, not yet logged: {@code kept} logs it, once. */
  static RuntimeException unlogged(final RuntimeException failure) {
    return failure instanceof Unvalued unvalued ? unvalued : new Unvalued(failure);
  }

  /** Whether {@code failure} is one a refusal keeps, as {@link #kept} keeps it. */
  static boolean isKept(final Throwable failure) {
    return failure instanceof Unvalued;
  }

  /**
   * Whether {@code kept}, a failure a refusal keeps, is {@code failure} as {@link #kept} keeps it.
   */
  static boolean keeps(final Throwable kept, final Throwable failure) {
    return kept == failure || (kept instanceof Unvalued unvalued && unvalued.of == failure);
  }

  /**
   * Logs once at {@code DEBUG} that {@code failure} was taken for a value refused at {@code field}:
   * its class and stack, without its message, so a bug a parse hides, as a missing setting, can be
   * found without the log repeating what was sent.
   */
  public static void taken(final RuntimeException failure, final String field) {
    if (!LOGGER.isLoggable(Level.DEBUG)) return;
    LOGGER.log(
      Level.DEBUG,
      "a " + failure.getClass().getName() + " was taken for a refused value" + (field == null ? "" : " at " + field),
      new Unvalued(failure)
    );
  }

  /** A failure with its class as its message, its stack, and the notes of where the mapper was. */
  private static final class Unvalued extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final transient RuntimeException of;

    // Whether it was logged, which happens once.
    private transient boolean logged;

    Unvalued(final RuntimeException of) {
      super(of.getClass().getName(), null, true, true);
      this.of = of;
      setStackTrace(of.getStackTrace());
      for (final var note : of.getSuppressed()) if (note instanceof MappedAt) addSuppressed(note);
    }
  }
}
