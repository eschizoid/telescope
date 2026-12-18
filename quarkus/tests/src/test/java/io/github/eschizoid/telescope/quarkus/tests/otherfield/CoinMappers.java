package io.github.eschizoid.telescope.quarkus.tests.otherfield;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.Mapper;

/** A {@code @Bridge} field of a pair declared as a {@code Mapper}, whose bean is of that type. */
public final class CoinMappers {

  private CoinMappers() {}

  @Bridge
  public static final Mapper<Coin, CoinDto> COIN = Telescope.mapper(Coin.class, CoinDto.class);

  /** The providers the processor generated for this package's fields. */
  public static final String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.otherfield.CoinToCoinDtoBridgeProvider",
  };
}
