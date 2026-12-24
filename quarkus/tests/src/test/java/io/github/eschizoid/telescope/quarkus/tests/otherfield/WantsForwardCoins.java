package io.github.eschizoid.telescope.quarkus.tests.otherfield;

import io.github.eschizoid.telescope.conversion.Mapper;
import jakarta.inject.Singleton;

/** Asks for a forward mapper of the pair the {@code TwoWayMapper} field declares. */
@Singleton
public class WantsForwardCoins {

  final Mapper<Coin, CoinDto> coins;

  WantsForwardCoins(final Mapper<Coin, CoinDto> coins) {
    this.coins = coins;
  }
}
