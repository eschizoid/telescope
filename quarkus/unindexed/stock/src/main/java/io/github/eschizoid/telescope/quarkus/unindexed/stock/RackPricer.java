package io.github.eschizoid.telescope.quarkus.unindexed.stock;

/** Prices a rack from what a change sends; the application declares the bean of it. */
public class RackPricer {

  private final int each;

  public RackPricer(final int each) {
    this.each = each;
  }

  public Integer price(final RackChanges changes) {
    return changes.quantity() == null ? null : changes.quantity() * each;
  }
}
