package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.otherfield.CoinMappers;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An injection point asking for one mapper type of a pair whose {@code @Bridge} field is declared
 * as another fails the build naming the field and the type its bean has.
 */
class MapperOfAnotherTypeRefusedTest {

  private static final String FIELD = "io.github.eschizoid.telescope.quarkus.tests.otherfield.CoinMappers.COIN";

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(CoinMappers.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class.getName(), CoinMappers.PROVIDERS)
    )
    .assertException(
      refusedWith(
        "No bean of type Mapper<Coin, CoinDto> for parameter 'coins' of" +
          " io.github.eschizoid.telescope.quarkus.tests.otherfield.WantsForwardCoins constructor: the @Bridge field " +
          FIELD +
          " converts Coin → CoinDto, and its bean is of type TwoWayMapper<Coin, CoinDto>. Inject TwoWayMapper<Coin," +
          " CoinDto>, or" +
          " declare " +
          FIELD +
          " as a Mapper<Coin, CoinDto>."
      )
    );

  @Test
  @DisplayName("a mapper type the pair's @Bridge field is not declared as fails the build naming the field")
  void aFieldOfAnotherTypeIsNamed() {
    fail("the application booted");
  }
}
