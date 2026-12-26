package io.github.eschizoid.telescope.conversion;

import java.io.PrintStream;

/**
 * What {@link Mapper#trace} saw: each field of what was made beside what it holds, marked {@code ✓}
 * where it was filled, {@code ✗} where a value was refused or a step or a bean failed, and {@code
 * –} where it was left empty, with the source value that failed or the place a null came from.
 *
 * <p>It holds text alone, no value the conversion was given or made. A text past 60 characters and
 * a container past 10 elements are cut, as is an object more than 5 levels down, each with how much
 * was left out.
 */
public final class Traced {

  private final String plain;
  private final String coloured;

  private Traced(final String plain, final String coloured) {
    this.plain = plain;
    this.coloured = coloured;
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> The trace whose text is {@code plain}, and {@code
   * coloured} with colour.
   */
  public static Traced of(final String plain, final String coloured) {
    return new Traced(plain, coloured);
  }

  /**
   * Writes the trace to {@code System.out}: a filled field's mark and value in green, a failed
   * one's mark and reason in red, and an empty one's in yellow; with no colour where the
   * environment variable {@code NO_COLOR} is set.
   */
  public void print() {
    print(System.out);
  }

  /** Writes the trace to {@code out}, as {@link #print()} writes it. */
  public void print(final PrintStream out) {
    out.println(System.getenv("NO_COLOR") == null ? coloured : plain);
  }

  /** The trace, with no colour, for a file, a test or a log. */
  @Override
  public String toString() {
    return plain;
  }
}
