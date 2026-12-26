package io.github.eschizoid.telescope.quarkus.tests.twofields;

import io.github.eschizoid.telescope.conversion.MapperProvider;
import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * A provider recording a field of {@link SecondCoins} for {@code Coin -> CoinDto}, as a compilation
 * that never saw the other field's would.
 */
public final class SecondCoinsProvider implements MapperProvider {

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
    return Mapper.class;
  }

  @Override
  public Object code() {
    return "no bridge";
  }
}
