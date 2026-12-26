package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.services.ShopMappers;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A mapper asking a bean of which the application declares none fails startup naming the field, the
 * word and the bean.
 */
class ServiceBeanMissingRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(ShopMappers.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class.getName(), ShopMappers.PROVIDERS)
    )
    .assertException(
      refusedWith(
        "The mapper ShopMappers.LINE needs a bean of Catalog, for set(Line::getPrice).fromService(Catalog::price), and" +
          " the application declares none. Declare a bean of" +
          " io.github.eschizoid.telescope.quarkus.tests.services.Catalog, or, if the application declares one that" +
          " Quarkus removed as unused, mark it @Unremovable."
      )
    );

  @Test
  @DisplayName("a service with no bean fails startup")
  void missingServiceFailsStartup() {
    fail("the application booted");
  }
}
