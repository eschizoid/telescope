package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.quarkus.tests.unindexed.NeedsRacks;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An updater of a module that carries no index, asked for by the application, whose words ask a
 * bean the application does not declare, fails startup naming the field, the word and the service,
 * as one of the application's own does.
 */
class UnindexedServiceMissingRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addClasses(NeedsRacks.class))
    .assertException(
      refusedWith(
        "The bean RackMappers.RACK cannot be made: set(Rack::getPrice).fromService(RackPricer::price) of the mapper" +
          " io.github.eschizoid.telescope.quarkus.unindexed.stock.RackMappers.RACK calls a RackPricer, and the" +
          " container holds no bean of io.github.eschizoid.telescope.quarkus.unindexed.stock.RackPricer"
      )
    );

  @Test
  @DisplayName("an updater of such a module whose service has no bean fails startup")
  void missingServiceFailsStartup() {
    fail("the application booted");
  }
}
