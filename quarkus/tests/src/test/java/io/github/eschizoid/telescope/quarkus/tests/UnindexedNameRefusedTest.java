package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.ownbins.StockMappers;
import io.github.eschizoid.telescope.quarkus.tests.unindexed.NamedModuleBins;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A point naming a module's mapper by a short name the application's own mapper holds fails the
 * build saying the name the module's mapper has.
 */
class UnindexedNameRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addClasses(NamedModuleBins.class)
        .addPackage(StockMappers.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class.getName(), StockMappers.PROVIDERS)
    )
    .assertException(
      refusedWith(
        "named StockMappers.BIN for io.github.eschizoid.telescope.quarkus.tests.unindexed.NamedModuleBins#bins: the" +
          " bean of that type is named io.github.eschizoid.telescope.quarkus.unindexed.stock.StockMappers.BIN." +
          " Inject it with @Named(\"io.github.eschizoid.telescope.quarkus.unindexed.stock.StockMappers.BIN\")."
      )
    );

  @Test
  @DisplayName("a module's mapper asked for by a name it does not have fails the build saying the name it has")
  void aWrongNameIsRefusedWithTheRightOne() {
    fail("the application booted");
  }
}
