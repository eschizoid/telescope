package io.github.eschizoid.telescope.quarkus.tests.askscoins;

import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import io.github.eschizoid.telescope.quarkus.tests.twofields.Coin;
import io.github.eschizoid.telescope.quarkus.tests.twofields.CoinDto;
import jakarta.inject.Singleton;

/** Asks for a {@code TwoWayMapper} of a pair two forward mapper fields declare. */
@Singleton
public class WantsCoinMapper {

  final TwoWayMapper<Coin, CoinDto> coins;

  WantsCoinMapper(final TwoWayMapper<Coin, CoinDto> coins) {
    this.coins = coins;
  }
}
