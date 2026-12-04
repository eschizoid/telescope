package io.github.eschizoid.telescope.quarkus.tests.twofields;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.ForwardMapper;

/**
 * A provider recording a field of {@link FirstCoins} for {@code Coin -> CoinDto}, as a compilation
 * that never saw the other field's would.
 */
public final class FirstCoinsProvider implements BridgeProvider {

  /** Made by ServiceLoader. */
  public FirstCoinsProvider() {}

  @Override
  public Class<?> sourceType() {
    return Coin.class;
  }

  @Override
  public Class<?> targetType() {
    return CoinDto.class;
  }

  @Override
  public Class<?> declaringType() {
    return FirstCoins.class;
  }

  @Override
  public String fieldName() {
    return "COIN";
  }

  @Override
  public Class<?> fieldType() {
    return ForwardMapper.class;
  }

  @Override
  public Object bridge() {
    return "no bridge";
  }
}
