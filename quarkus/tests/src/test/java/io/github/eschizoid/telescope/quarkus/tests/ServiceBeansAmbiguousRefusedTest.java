package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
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
        .addAsServiceProvider(BridgeProvider.class.getName(), ShopMappers.PROVIDERS)
    )
    .assertException(
      refusedWith(
        "The mapper ShopMappers.LINE needs one bean of Catalog, for set(Line::getPrice).fromService(Catalog::price), and" +
          " the application declares 2, retail and wholesale, with none primary. Mark one primary, or keep one bean" +
          " of io.github.eschizoid.telescope.quarkus.tests.services.Catalog."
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
