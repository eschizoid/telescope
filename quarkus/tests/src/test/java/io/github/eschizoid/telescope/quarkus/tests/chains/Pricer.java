package io.github.eschizoid.telescope.quarkus.tests.chains;

/** Prices a box; each application declares the bean of it it means to have. */
public class Pricer {

  private final int each;

  public Pricer(final int each) {
    this.each = each;
  }

  public int price(final Box box) {
    return box.quantity() * each;
  }
}
