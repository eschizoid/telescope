package io.github.eschizoid.telescope.quarkus.tests.twofields;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.ForwardMapper;

/**
 * A provider recording a field of {@link SecondCoins} for {@code Coin -> CoinDto}, as a compilation
 * that never saw the other field's would.
 */
public final class SecondCoinsProvider implements BridgeProvider {

  /** Made by ServiceLoader. */
  public SecondCoinsProvider() {}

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
    return SecondCoins.class;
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
