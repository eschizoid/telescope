package io.github.eschizoid.telescope.quarkus.tests.askscoins;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.tests.twofields.Coin;
import io.github.eschizoid.telescope.quarkus.tests.twofields.CoinDto;
import jakarta.inject.Singleton;

/** Asks for a {@code Mapper} of a pair two forward mapper fields declare. */
@Singleton
public class WantsCoinMapper {

  final Mapper<Coin, CoinDto> coins;

  WantsCoinMapper(final Mapper<Coin, CoinDto> coins) {
    this.coins = coins;
  }
}
