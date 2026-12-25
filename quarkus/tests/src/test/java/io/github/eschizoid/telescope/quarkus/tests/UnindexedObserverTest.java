package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.quarkus.tests.unindexed.ObserverBins;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.StockMappers;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** An observer method's parameter asking for a module's mapper by its type is handed it. */
class UnindexedObserverTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar.addClasses(ObserverBins.class)
  );

  @Test
  @DisplayName("a startup observer's parameter of a module's mapper type is handed that mapper")
  void anObserverIsHandedTheModulesMapper() {
    assertThat(ObserverBins.seen).isSameAs(StockMappers.BIN);
  }
}
