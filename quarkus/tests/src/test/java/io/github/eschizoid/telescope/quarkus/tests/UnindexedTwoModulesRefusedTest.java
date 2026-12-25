package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.quarkus.tests.unindexed.NeedsLabels;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An injection point with no name, of a type two modules that carry no index each declare a mapper
 * of, is the container's own ambiguity, which names both fields' beans.
 */
class UnindexedTwoModulesRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addClasses(NeedsLabels.class))
    .assertException(failure -> {
      final var messages = new StringBuilder();
      for (Throwable cause = failure; cause != null; cause = cause.getCause()) messages.append(cause.getMessage());
      assertThat(messages.toString())
        .contains("Ambiguous dependencies")
        .contains("StockMappers.LABEL")
        .contains("PricingMappers.LABEL");
    });

  @Test
  @DisplayName("an unnamed injection point of a type two modules give fails the build naming both beans")
  void unnamedInjectionIsAmbiguous() {
    fail("the application booted");
  }
}
