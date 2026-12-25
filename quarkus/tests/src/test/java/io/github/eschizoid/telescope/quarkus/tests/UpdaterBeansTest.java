package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.quarkus.tests.updaters.Shelf;
import io.github.eschizoid.telescope.quarkus.tests.updaters.ShelfChanges;
import io.github.eschizoid.telescope.quarkus.tests.updaters.ShelfMappers;
import io.github.eschizoid.telescope.quarkus.tests.updaters.ShelfPricer;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A field holding an {@code apply(...).to(...)} updater is a bean of the field's generic type, as
 * any other mapper field is, bound to the bean its words ask.
 */
class UpdaterBeansTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addClass(Pricers.class)
      .addPackage(ShelfMappers.class.getPackage())
      .addAsServiceProvider(BridgeProvider.class.getName(), ShelfMappers.PROVIDERS)
  );

  @ApplicationScoped
  public static class Pricers {

    @Produces
    @Singleton
    ShelfPricer pricer() {
      return new ShelfPricer(3);
    }
  }

  @Inject
  Updater<ShelfChanges, Shelf> shelves;

  @Test
  @DisplayName("an updater asking a bean is injected by its type, bound to the bean")
  void boundUpdaterIsInjected() {
    final var shelf = new Shelf();
    assertThat(shelves.replace(shelf, new ShelfChanges(null, "mug", 2))).isSameAs(shelf);
    assertThat(shelf.getPrice()).isEqualTo(6);
    assertThat(shelves.update(shelf, new ShelfChanges(null, null, 5)).getQuantity()).isEqualTo(5);
    assertThat(shelf.getPrice()).isEqualTo(15);
  }
}
