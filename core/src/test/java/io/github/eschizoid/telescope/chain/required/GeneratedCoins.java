package io.github.eschizoid.telescope.chain.required;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** A chain the processor generates code for. */
public interface GeneratedCoins {
  Mapper<Coin, CoinDto> COIN = map(Coin.class).to(CoinDto.class);
}
