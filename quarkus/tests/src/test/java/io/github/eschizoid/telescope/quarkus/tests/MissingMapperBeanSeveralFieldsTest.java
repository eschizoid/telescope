package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.askscoins.WantsCoinMapper;
import io.github.eschizoid.telescope.quarkus.tests.twofields.FirstCoinsProvider;
import io.github.eschizoid.telescope.quarkus.tests.twofields.SecondCoinsProvider;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The report of a missing mapper bean names every {@code @Bridge} field of the pair declared as
 * another mapper type by its bean name, in the order of the fields' binary names whatever order
 * their providers are listed in, and, as two share a type, says to pick one with {@code @Named}.
 */
class MissingMapperBeanSeveralFieldsTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(FirstCoinsProvider.class.getPackage())
        .addClasses(WantsCoinMapper.class)
        .addAsServiceProvider(BridgeProvider.class, SecondCoinsProvider.class, FirstCoinsProvider.class)
    )
    .assertException(
      refusedWith(
        "No bean of type TwoWayMapper<Coin, CoinDto> for parameter 'coins' of" +
          " io.github.eschizoid.telescope.quarkus.tests.askscoins.WantsCoinMapper constructor: the @Bridge fields" +
          " FirstCoins.COIN (ForwardMapper<Coin, CoinDto>) and SecondCoins.COIN (ForwardMapper<Coin, CoinDto>)" +
          " convert Coin → CoinDto, and none is a TwoWayMapper<Coin, CoinDto>. Inject the type of one of them with" +
          " @Named and its bean name, as @Named(\"FirstCoins.COIN\"), or declare one of them as a TwoWayMapper<Coin," +
          " CoinDto>."
      )
    );

  @Test
  @DisplayName("several fields of one type are named by bean name and picked with @Named")
  void severalFieldsAreNamedTogether() {
    fail("the application booted");
  }
}
