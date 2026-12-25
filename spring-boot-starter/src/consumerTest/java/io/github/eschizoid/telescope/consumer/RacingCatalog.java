package io.github.eschizoid.telescope.consumer;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The guide's catalog, which runs one task the next time it prices a line, before it answers: in
 * the middle of the request that asked, after that request has read the order and before it
 * flushes.
 */
public class RacingCatalog extends Catalog {

  private final AtomicReference<Runnable> next = new AtomicReference<>();

  /** Runs {@code task} the next time a line is priced, once. */
  public void beforeNextPrice(final Runnable task) {
    next.set(task);
  }

  @Override
  public BigDecimal price(final Priced line) {
    final var task = next.getAndSet(null);
    if (task != null) task.run();
    return super.price(line);
  }
}
