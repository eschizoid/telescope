package io.github.eschizoid.telescope.quarkus.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.tests.otherfield.Coin;
import io.github.eschizoid.telescope.quarkus.tests.otherfield.CoinDto;
import io.github.eschizoid.telescope.quarkus.tests.otherfield.CoinMappers;
import io.github.eschizoid.telescope.quarkus.tests.twofields.FirstCoins;
import io.github.eschizoid.telescope.quarkus.tests.twofields.FirstCoinsProvider;
import io.github.eschizoid.telescope.quarkus.tests.twofields.SecondCoins;
import io.github.eschizoid.telescope.quarkus.tests.twofields.SecondCoinsProvider;
import java.io.IOException;
import java.util.List;
import org.jboss.jandex.DotName;
import org.jboss.jandex.Index;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins which {@code @Bridge} fields the report of a missing mapper bean names: a field of the pair
 * declared as another mapper type than the one asked, of a class in the application's index, the
 * only kind the extension registers a bean of; several of them by binary name, whatever order their
 * providers are listed in.
 */
class FieldsOfAnotherTypeTest {

  private static final DotName MAPPER = DotName.createSimple(EditMapper.class);
  private static final DotName FORWARD_MAPPER = DotName.createSimple(Mapper.class);

  private static BridgeProvider coins() throws ReflectiveOperationException {
    return (BridgeProvider) Class.forName(CoinMappers.PROVIDERS[0]).getConstructor().newInstance();
  }

  private static List<String> named(
    final List<BridgeProvider> providers,
    final Index index,
    final DotName asked,
    final Class<?> source,
    final Class<?> target
  ) {
    return TelescopeProcessor.fieldsOfAnotherType(
      providers,
      index,
      asked,
      DotName.createSimple(source),
      DotName.createSimple(target)
    )
      .stream()
      .map(BridgeRegistry::fullBeanName)
      .toList();
  }

  @Test
  @DisplayName("a field of the pair declared as another type, of an indexed class, is named")
  void anIndexedFieldOfAnotherTypeIsNamed() throws ReflectiveOperationException, IOException {
    assertEquals(
      List.of(CoinMappers.class.getName() + ".COIN"),
      named(List.of(coins()), Index.of(CoinMappers.class), FORWARD_MAPPER, Coin.class, CoinDto.class)
    );
  }

  @Test
  @DisplayName("a field of a class outside the application's index is not named")
  void aFieldOutsideTheIndexIsNotNamed() throws ReflectiveOperationException, IOException {
    assertEquals(List.of(), named(List.of(coins()), Index.of(Coin.class), FORWARD_MAPPER, Coin.class, CoinDto.class));
  }

  @Test
  @DisplayName(
    "a field of the pair whose class is outside the application's index is named as unindexed, and one inside" +
      " is not"
  )
  void anUnindexedFieldIsNamed() throws ReflectiveOperationException, IOException {
    final var coin = DotName.createSimple(Coin.class);
    final var dto = DotName.createSimple(CoinDto.class);
    assertEquals(
      List.of(CoinMappers.class.getName() + ".COIN"),
      TelescopeProcessor.unindexedFields(List.of(coins()), Index.of(Coin.class), coin, dto)
    );
    assertEquals(
      List.of(),
      TelescopeProcessor.unindexedFields(List.of(coins()), Index.of(CoinMappers.class), coin, dto)
    );
    assertEquals(List.of(), TelescopeProcessor.unindexedFields(List.of(coins()), Index.of(Coin.class), dto, coin));
  }

  @Test
  @DisplayName("a field declared as the asked type is not named")
  void aFieldOfTheAskedTypeIsNotNamed() throws ReflectiveOperationException, IOException {
    assertEquals(List.of(), named(List.of(coins()), Index.of(CoinMappers.class), MAPPER, Coin.class, CoinDto.class));
  }

  @Test
  @DisplayName("several fields are named by binary name, whatever order their providers are listed in")
  void severalFieldsAreNamedInOrder() throws IOException {
    final var first = new FirstCoinsProvider();
    assertEquals(
      List.of(FirstCoins.class.getName() + ".COIN", SecondCoins.class.getName() + ".COIN"),
      named(
        List.of(new SecondCoinsProvider(), first),
        Index.of(FirstCoins.class, SecondCoins.class),
        MAPPER,
        first.sourceType(),
        first.targetType()
      )
    );
  }
}
