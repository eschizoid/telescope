package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** A bean that hands out one unit of stock for each item it is asked about, and records them. */
public class Stock {

  /** The units left. */
  public final AtomicInteger left = new AtomicInteger();

  /** Each item asked about, in the order asked. */
  public final List<ItemLine> asked = new ArrayList<>();

  public int take(final ItemLine line) {
    asked.add(line);
    if (left.getAndDecrement() <= 0) throw new IllegalStateException("no stock left for " + line);
    return line.quantity();
  }
}
