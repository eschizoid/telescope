package io.github.eschizoid.telescope.internal.pairing;

import java.io.Serial;
import java.util.ArrayDeque;

/**
 * A container class a mapper could not build: its constructor threw while a generated mapper built
 * one, which the failure carries as its cause, or its builder's {@code build()} gave a value of
 * another class. On its way out of the nested conversions each adds the property it was built for.
 * The failure is the application's, never a value a client sent, so it is no {@link
 * IllegalArgumentException}: {@code check}, {@code update} and {@code replace} throw it as they
 * throw any other failure of the application's code, and do not read it as a refused value. The
 * message is rendered from the path when it is read, in the words {@link
 * PairingMessages#containerNotBuilt} or {@link PairingMessages#builderGaveOther} gives.
 */
public final class ContainerNotBuilt extends IllegalStateException {

  @Serial
  private static final long serialVersionUID = 1L;

  private final transient ArrayDeque<String> segments = new ArrayDeque<>();

  /** Why the container was not built, without its path. */
  private final String reason;

  /**
   * The failure of a container of class {@code container}, as source code names it, whose
   * constructor threw {@code thrown}.
   */
  public ContainerNotBuilt(final String container, final Throwable thrown) {
    this(thrown, PairingMessages.containerNotBuilt(container, thrown));
  }

  private ContainerNotBuilt(final Throwable thrown, final String reason) {
    super(null, thrown);
    this.reason = reason;
  }

  /**
   * The failure of a container of class {@code container}, as source code names it, whose builder's
   * {@code build()} gave a value of class {@code given}.
   */
  public static ContainerNotBuilt builtOther(final String container, final String given) {
    return new ContainerNotBuilt(null, PairingMessages.builderGaveOther(container, given));
  }

  /** The failure, now inside the property {@code name}; unchanged for a null {@code name}. */
  public ContainerNotBuilt under(final String name) {
    if (name != null) segments.addFirst(name);
    return this;
  }

  @Override
  public String getMessage() {
    return segments.isEmpty() ? reason : String.join(".", segments) + ": " + reason;
  }
}
