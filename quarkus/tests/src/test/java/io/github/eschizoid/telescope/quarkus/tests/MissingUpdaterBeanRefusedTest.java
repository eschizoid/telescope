package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.quarkus.tests.noupdater.NeedsUpdater;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An injection point asking for an updater no field declares fails the build naming the word that
 * declares one.
 */
class MissingUpdaterBeanRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addPackage(NeedsUpdater.class.getPackage()))
    .assertException(
      refusedWith(
        "No bean of type Updater<Change, Target> for parameter 'changes' of" +
          " io.github.eschizoid.telescope.quarkus.tests.noupdater.NeedsUpdater constructor: telescope registers a" +
          " bean for each updater telescope-codegen compiled, and none was registered for Change → Target. Declare" +
          " the updater as a static final field initialised by apply(Change.class).to(Target.class), and put" +
          " telescope-codegen on the annotation processor path of the module that compiles it."
      )
    );

  @Test
  @DisplayName("an updater no field provides fails the build naming apply and the processor")
  void missingUpdaterBeanFailsTheBuild() {
    fail("the application booted");
  }
}
