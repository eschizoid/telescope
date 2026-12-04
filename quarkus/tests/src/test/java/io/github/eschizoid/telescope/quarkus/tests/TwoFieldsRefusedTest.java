package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.rest.TelescopeResponse;
import io.github.eschizoid.telescope.quarkus.tests.twofields.Coin;
import io.github.eschizoid.telescope.quarkus.tests.twofields.CoinDto;
import io.github.eschizoid.telescope.quarkus.tests.twofields.FirstCoinsProvider;
import io.github.eschizoid.telescope.quarkus.tests.twofields.SecondCoinsProvider;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** Two fields compiled apart for one pair fail startup where a body maps the pair, naming both. */
class TwoFieldsRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addClasses(Coins.class)
        .addPackage(Coin.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class, FirstCoinsProvider.class, SecondCoinsProvider.class)
    )
    .assertException(
      refusedWith(
        "Coins#coin: Two @Bridge fields declare Coin -> CoinDto, io.github.eschizoid.telescope.quarkus.tests.twofields.FirstCoins.COIN and" +
          " io.github.eschizoid.telescope.quarkus.tests.twofields.SecondCoins.COIN, so the endpoint cannot tell which maps it. Keep one field for the pair," +
          " or declare a Mapper bean for it, which the endpoint takes first."
      )
    );

  @Path("/coins")
  public static class Coins {

    @GET
    @TelescopeResponse(to = CoinDto.class)
    public Coin coin() {
      return new Coin("c");
    }
  }

  @Test
  @DisplayName("two fields for one pair fail startup")
  void twoFieldsFailStartup() {
    fail("the application booted");
  }
}
