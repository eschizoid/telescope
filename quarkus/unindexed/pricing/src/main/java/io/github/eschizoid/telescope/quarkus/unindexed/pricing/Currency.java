package io.github.eschizoid.telescope.quarkus.unindexed.pricing;

/** Writes a price in one currency; the application declares the bean of it. */
public class Currency {

  private final String symbol;

  public Currency(final String symbol) {
    this.symbol = symbol;
  }

  public String format(final Price price) {
    return symbol + price.cents() / 100 + "." + String.format("%02d", price.cents() % 100);
  }
}
