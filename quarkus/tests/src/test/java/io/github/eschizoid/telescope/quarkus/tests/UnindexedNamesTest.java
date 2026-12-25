package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.ownbins.StockMappers;
import io.github.eschizoid.telescope.quarkus.tests.unindexed.BinNames;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.Bin;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.BinView;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The application's own mapper keeps its short name beside a module's mapper of the same class and
 * field name, which takes its binary name.
 */
class UnindexedNamesTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addClasses(BinNames.class)
      .addPackage(StockMappers.class.getPackage())
      .addAsServiceProvider(BridgeProvider.class.getName(), StockMappers.PROVIDERS)
  );

  @Inject
  BinNames names;

  @Inject
  BeanManager beans;

  @Test
  @DisplayName(
    "the application's own mapper keeps its short name, and a module's of the same name takes its binary name"
  )
  void theApplicationKeepsItsName() {
    assertThat(names.boxes).isSameAs(StockMappers.BIN);
    assertThat(names.bins.map(new Bin("B-1", 2))).isEqualTo(new BinView("B-1", 2));
    assertThat(beans.getBeans("io.github.eschizoid.telescope.quarkus.unindexed.stock.StockMappers.BIN")).hasSize(1);
  }
}
