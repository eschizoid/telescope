package io.github.eschizoid.telescope.codegen.lombok.fixtures;

/** Fixture: a conversion that appends each value it converts to {@link #LOG}. */
public final class OrderedLog {

  /** Every value converted, in the order the conversions ran. */
  public static final StringBuilder LOG = new StringBuilder();

  /** The instance the steps of {@code OrderedLombokSource.TARGET} convert through. */
  public static final OrderedLog INSTANCE = new OrderedLog();

  /** Appends {@code value} to the log and returns it. */
  public String forward(final String value) {
    LOG.append(value).append(';');
    return value;
  }
}
