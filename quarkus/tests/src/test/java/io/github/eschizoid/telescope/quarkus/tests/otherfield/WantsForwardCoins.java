package io.github.eschizoid.telescope.quarkus.tests.otherfield;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
import jakarta.inject.Singleton;

/** Asks for a forward mapper of the pair the {@code Mapper} field declares. */
@Singleton
public class WantsForwardCoins {

  final ForwardMapper<Coin, CoinDto> coins;

  WantsForwardCoins(final ForwardMapper<Coin, CoinDto> coins) {
    this.coins = coins;
  }
}
