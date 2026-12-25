package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.askupdaters.Shelves;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An injection point asking for a forward mapper of a pair an updater changes fails the build
 * naming the updater and the type its bean has, and, where two updaters change the pair, both, by
 * the bean names {@code @Named} picks one by.
 */
class UpdaterAskedAsMapperRefusedTest {

  private static final String AT = "io.github.eschizoid.telescope.quarkus.tests.askupdaters.";

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar.addPackage(Shelves.class.getPackage()).addAsServiceProvider(BridgeProvider.class.getName(), Shelves.PROVIDERS)
    )
    .assertException(failure -> {
      refusedWith(
        "No bean of type Mapper<Rename, Shelf> for parameter 'renames' of " +
          AT +
          "WantsMappers constructor: the mapper " +
          AT +
          "Shelves.RENAME converts Rename → Shelf, and its bean is of type Updater<Rename, Shelf>. Inject" +
          " Updater<Rename, Shelf>."
      ).accept(failure);
      refusedWith(
        "No bean of type Mapper<Restock, Shelf> for parameter 'restocks' of " +
          AT +
          "WantsMappers constructor: the mappers MoreShelves.RESTOCK (Updater<Restock, Shelf>) and Shelves.RESTOCK" +
          " (Updater<Restock, Shelf>) convert Restock → Shelf, and none is a Mapper<Restock, Shelf>. Inject the" +
          " type of one of them with @Named and its bean name, as @Named(\"MoreShelves.RESTOCK\")."
      ).accept(failure);
    });

  @Test
  @DisplayName("a forward mapper asked of a pair updaters change fails the build naming each updater")
  void theUpdatersOfThePairAreNamed() {
    fail("the application booted");
  }
}
