package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Receipt;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Sale;
import io.github.eschizoid.telescope.quarkus.tests.receipts.shop.ShopMappers;
import io.github.eschizoid.telescope.quarkus.tests.receipts.warehouse.WarehouseMappers;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An injection point of a pair two mapper fields declare, with no name, is the container's own
 * ambiguity, which names both fields' beans.
 */
class TwoMappersUnqualifiedRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addClasses(Sale.class, Receipt.class, Clerk.class)
        .addPackage(ShopMappers.class.getPackage())
        .addPackage(WarehouseMappers.class.getPackage())
        .addAsServiceProvider(
          BridgeProvider.class.getName(),
          Stream.concat(Stream.of(ShopMappers.PROVIDERS), Stream.of(WarehouseMappers.PROVIDERS)).toArray(String[]::new)
        )
    )
    .assertException(failure -> {
      final var messages = new StringBuilder();
      for (Throwable cause = failure; cause != null; cause = cause.getCause()) messages.append(cause.getMessage());
      assertThat(messages.toString())
        .contains("Ambiguous dependencies")
        .contains("ShopMappers.RECEIPT")
        .contains("WarehouseMappers.RECEIPT");
    });

  @ApplicationScoped
  public static class Clerk {

    @Inject
    ForwardMapper<Sale, Receipt> receipts;
  }

  @Test
  @DisplayName("an unnamed injection point of the pair fails the build naming both beans")
  void unnamedInjectionIsAmbiguous() {
    fail("the application booted");
  }
}
