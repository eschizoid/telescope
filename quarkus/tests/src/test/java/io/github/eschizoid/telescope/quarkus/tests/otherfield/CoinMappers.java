package io.github.eschizoid.telescope.quarkus.tests.otherfield;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;

/**
 * A {@code @Bridge} field of a pair declared as an {@code EditMapper}, whose bean is of that type.
 */
public final class CoinMappers {

  private CoinMappers() {}

  @Bridge
  public static final EditMapper<Coin, CoinDto> COIN = Telescope.edits(Coin.class, CoinDto.class);

  /** The providers the processor generated for this package's fields. */
  public static final String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.otherfield.CoinToCoinDtoBridgeProvider",
  };
}
