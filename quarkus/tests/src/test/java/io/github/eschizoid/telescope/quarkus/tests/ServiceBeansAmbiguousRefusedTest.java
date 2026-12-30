package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.MapperProvider;
import io.github.eschizoid.telescope.quarkus.tests.services.Catalog;
import io.github.eschizoid.telescope.quarkus.tests.services.ShopMappers;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** Two beans of a class a mapper asks for, with none primary, fail startup naming both. */
class ServiceBeansAmbiguousRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addClasses(TwoCatalogs.class)
        .addPackage(ShopMappers.class.getPackage())
        .addAsServiceProvider(MapperProvider.class.getName(), ShopMappers.PROVIDERS)
    )
    .assertException(
      refusedWith(
        "The bean ShopMappers.LINE cannot be made: set(Line::getPrice).fromService(Catalog::price) of the mapper" +
          " io.github.eschizoid.telescope.quarkus.tests.services.ShopMappers.LINE calls one Catalog, and the container" +
          " holds 2 beans of io.github.eschizoid.telescope.quarkus.tests.services.Catalog, retail and wholesale, and" +
          " marks none as the one to use"
      )
    );

  @ApplicationScoped
  public static class TwoCatalogs {

    @Produces
    @Singleton
    @Named("retail")
    Catalog retail() {
      return new Catalog(10);
    }

    @Produces
    @Singleton
    @Named("wholesale")
    Catalog wholesale() {
      return new Catalog(5);
    }
  }

  @Test
  @DisplayName("two beans of a service with none primary fail startup")
  void twoServicesFailStartup() {
    fail("the application booted");
  }
}
