package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.othermodule.NeedsShelves;
import io.github.eschizoid.telescope.quarkus.tests.updaters.Shelf;
import io.github.eschizoid.telescope.quarkus.tests.updaters.ShelfChanges;
import io.github.eschizoid.telescope.quarkus.tests.updaters.ShelfMappers;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import org.jboss.shrinkwrap.api.asset.EmptyAsset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An updater declared in a module of its own, which the application indexes, is injected into a
 * bean of the application, bound to the bean its words ask.
 */
class UpdaterOfAnotherModuleTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addPackage(NeedsShelves.class.getPackage()))
    .withAdditionalDependency(module ->
      module
        .addPackage(ShelfMappers.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class.getName(), ShelfMappers.PROVIDERS)
        .addAsManifestResource(EmptyAsset.INSTANCE, "beans.xml")
    );

  @Inject
  NeedsShelves needs;

  @Test
  @DisplayName("an updater of an indexed module of its own is injected, bound to the bean it asks")
  void theUpdaterIsInjected() {
    final var shelf = new Shelf();
    needs.shelves.replace(shelf, new ShelfChanges(null, "mug", 2));
    assertThat(shelf.getPrice()).isEqualTo(6);
  }
}
