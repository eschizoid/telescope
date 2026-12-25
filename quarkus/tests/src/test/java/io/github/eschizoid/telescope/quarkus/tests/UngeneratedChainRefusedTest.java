package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.quarkus.tests.ungenerated.CoinMappers;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * With the {@code telescope.require-generated} system property set on the JVM, a chain of the
 * application whose provider is not registered, so it has no generated code, fails startup in the
 * words its first {@code map} would use, though no bean touches it.
 */
class UngeneratedChainRefusedTest {

  private static final String AT = "io.github.eschizoid.telescope.quarkus.tests.ungenerated.";

  // The property is set on the JVM the tests share before the application is built, and cleared
  // by the after-all customizer, which runs once the application is closed whether it started or
  // not.
  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addPackage(CoinMappers.class.getPackage()))
    .setBeforeAllCustomizer(() -> System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true"))
    .setAfterAllCustomizer(() -> System.clearProperty(BridgeRegistry.REQUIRE_GENERATED))
    .assertException(failure -> {
      final var messages = new StringBuilder();
      for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
        messages.append('\n').append(cause.getMessage());
      }
      // Why it has none depends on what the application's class path holds of the
      // processor's
      // records, so the field, its pair and the refusal are what is pinned.
      assertThat(messages.toString()).contains(
        "\nCoinMappers.COIN: telescope.require-generated is set, and the mapper " +
          AT +
          "CoinMappers.COIN (Coin → CoinDto) has no generated code: "
      );
    });

  @Test
  @DisplayName("an application's chain with no generated code fails startup when generated code is required")
  void ungeneratedChainFailsStartup() {
    fail("the application booted");
  }
}
