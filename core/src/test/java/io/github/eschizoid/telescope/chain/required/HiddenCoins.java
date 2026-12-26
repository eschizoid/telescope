package io.github.eschizoid.telescope.chain.required;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** A chain held by a private field, whose generated code no provider names. */
public final class HiddenCoins {

  private HiddenCoins() {}

  private static final Mapper<Coin, CoinDto> COIN = map(Coin.class).to(CoinDto.class);

  /** What the private chain makes of {@code coin}. */
  public static CoinDto view(final Coin coin) {
    return COIN.map(coin);
  }
}
