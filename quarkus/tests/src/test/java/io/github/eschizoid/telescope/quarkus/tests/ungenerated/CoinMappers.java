package io.github.eschizoid.telescope.quarkus.tests.ungenerated;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** A chain whose provider no test application registers, so it has no generated code there. */
public interface CoinMappers {
  Mapper<Coin, CoinDto> COIN = map(Coin.class).to(CoinDto.class);
}
