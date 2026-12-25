package io.github.eschizoid.telescope.quarkus.tests.askscoins;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.quarkus.tests.twofields.Coin;
import io.github.eschizoid.telescope.quarkus.tests.twofields.CoinDto;
import jakarta.inject.Singleton;

/** Asks for an {@code EditMapper} of a pair two forward mapper fields declare. */
@Singleton
public class WantsCoinMapper {

  final EditMapper<Coin, CoinDto> coins;

  WantsCoinMapper(final EditMapper<Coin, CoinDto> coins) {
    this.coins = coins;
  }
}
