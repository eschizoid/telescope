package io.github.eschizoid.telescope.quarkus.tests.updaters;

/** Prices a shelf from what a change sends; the application declares the bean of it. */
public class ShelfPricer {

  private final int each;

  public ShelfPricer(final int each) {
    this.each = each;
  }

  public Integer price(final ShelfChanges changes) {
    return changes.quantity() == null ? null : changes.quantity() * each;
  }
}
