package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.ownlabels.AppLabels;
import io.github.eschizoid.telescope.quarkus.tests.unindexed.NeedsLabels;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An injection point with no name, of a type the application's own mapper and the mappers of
 * modules that carry no index share, is the container's own ambiguity, which names every one.
 */
class UnindexedAndOwnFieldRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addClasses(NeedsLabels.class)
        .addPackage(AppLabels.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class.getName(), AppLabels.PROVIDERS)
    )
    .assertException(failure -> {
      final var messages = new StringBuilder();
      for (Throwable cause = failure; cause != null; cause = cause.getCause()) messages.append(cause.getMessage());
      assertThat(messages.toString())
        .contains("Ambiguous dependencies")
        .contains("AppLabels.LABEL")
        .contains("StockMappers.LABEL")
        .contains("PricingMappers.LABEL");
    });

  @Test
  @DisplayName("an unnamed injection point of a type the application and a module both give fails the build naming all")
  void unnamedInjectionIsAmbiguous() {
    fail("the application booted");
  }
}
