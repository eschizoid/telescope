package io.github.eschizoid.telescope.internal.pairing;

import java.io.Serial;
import java.util.ArrayDeque;

/**
 * A container class whose constructor threw while a generated mapper built one, on its way out of
 * the nested conversions, which add the property it was built for as it passes. It carries what the
 * constructor threw as its cause. The failure is the application's, never a value a client sent, so
 * it is no {@link IllegalArgumentException}: {@code check}, {@code update} and {@code replace}
 * throw it as they throw any other failure of the application's code, and do not read it as a
 * refused value. The message is rendered from the path when it is read, in the words {@link
 * PairingMessages#containerNotBuilt} gives.
 */
public final class ContainerNotBuilt extends IllegalStateException {

  @Serial
  private static final long serialVersionUID = 1L;

  private final transient ArrayDeque<String> segments = new ArrayDeque<>();

  /** The container class, as source code names it. */
  private final String container;

  /**
   * The failure of a container of class {@code container}, as source code names it, whose
   * constructor threw {@code thrown}.
   */
  public ContainerNotBuilt(final String container, final Throwable thrown) {
    super(null, thrown);
    this.container = container;
  }

  /** The failure, now inside the property {@code name}; unchanged for a null {@code name}. */
  public ContainerNotBuilt under(final String name) {
    if (name != null) segments.addFirst(name);
    return this;
  }

  @Override
  public String getMessage() {
    final var reason = PairingMessages.containerNotBuilt(container, getCause());
    return segments.isEmpty() ? reason : String.join(".", segments) + ": " + reason;
  }
}
