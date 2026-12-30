package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.MapperProvider;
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
        .addAsServiceProvider(MapperProvider.class.getName(), ShopMappers.PROVIDERS)
    )
    .assertException(
      refusedWith(
        "The bean ShopMappers.LINE cannot be made: set(Line::getPrice).fromService(Catalog::price) of the mapper" +
          " io.github.eschizoid.telescope.quarkus.tests.services.ShopMappers.LINE calls a Catalog, and the container" +
          " holds no bean of io.github.eschizoid.telescope.quarkus.tests.services.Catalog"
      )
    );

  @Test
  @DisplayName("a service with no bean fails startup")
  void missingServiceFailsStartup() {
    fail("the application booted");
  }
}
