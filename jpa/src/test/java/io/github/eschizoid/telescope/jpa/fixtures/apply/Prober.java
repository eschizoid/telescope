package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * A bean that, asked for a price, builds a line through the shop's generated mapper and records the
 * identifier the line was built with.
 */
public class Prober {

  /** The identifier of each line built while a price was asked for. */
  public final List<Long> seen = new ArrayList<>();

  public BigDecimal price(final LineEdit line) {
    seen.add(OrderMappers.COPIED_LINE.with(new Catalog()).map(new LineEdit(7L, "mug", 1)).getId());
    return new BigDecimal("1.00");
  }
}
