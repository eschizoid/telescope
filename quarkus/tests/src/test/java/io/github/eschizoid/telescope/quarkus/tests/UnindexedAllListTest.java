package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.quarkus.tests.unindexed.ListBins;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.StockMappers;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** An {@code @All List} of a type a module that carries no index declares holds its mapper. */
class UnindexedAllListTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar.addClasses(ListBins.class)
  );

  @Inject
  ListBins list;

  @Test
  @DisplayName("an @All List of a module's mapper type holds that mapper")
  void anAllListHoldsTheModulesMapper() {
    assertThat(list.bins).containsExactly(StockMappers.BIN);
  }
}
