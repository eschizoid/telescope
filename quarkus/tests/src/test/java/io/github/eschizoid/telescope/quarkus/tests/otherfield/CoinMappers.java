package io.github.eschizoid.telescope.quarkus.tests.otherfield;

/**
 * A {@code @Bridge} field of a pair declared as a {@code TwoWayMapper}, whose bean is of that type.
 */
public final class CoinMappers {

  private CoinMappers() {}

  /** The providers the processor generated for this package's fields. */
  public static final String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.otherfield.CoinToCoinDtoBridgeProvider",
  };
}
