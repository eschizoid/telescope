package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.MapperProvider;
import io.github.eschizoid.telescope.quarkus.tests.chains.ChainMappers;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A chain asking a bean the application does not declare fails startup naming the field and the
 * word.
 */
class ChainServiceMissingRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(ChainMappers.class.getPackage())
        .addAsServiceProvider(MapperProvider.class.getName(), ChainMappers.PROVIDERS)
    )
    .assertException(
      refusedWith(
        "The bean ChainMappers.CRATE cannot be made: set(Crate::getPrice).fromService(Pricer::price) of the mapper" +
          " io.github.eschizoid.telescope.quarkus.tests.chains.ChainMappers.CRATE calls a Pricer, and the container" +
          " holds no bean of io.github.eschizoid.telescope.quarkus.tests.chains.Pricer"
      )
    );

  @Test
  @DisplayName("a chain's service with no bean fails startup")
  void missingServiceFailsStartup() {
    fail("the application booted");
  }
}
