package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.quarkus.tests.nochain.NeedsChain;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An injection point asking for a {@code Mapper} no field provides fails the build saying to
 * declare the mapper as a chain field and to put the processor on the path.
 */
class MissingChainBeanRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addPackage(NeedsChain.class.getPackage()))
    .assertException(
      refusedWith(
        "No bean of type Mapper<Change, Target> for parameter 'mapper' of" +
          " io.github.eschizoid.telescope.quarkus.tests.nochain.NeedsChain constructor: telescope registers a bean" +
          " for each mapper telescope-codegen compiled, and none was registered for Change → Target. Declare the" +
          " mapper as a static final field initialised by map(Change.class).to(Target.class), or in the older form" +
          " mark the field holding it with @Bridge, and put telescope-codegen on the annotation processor path of" +
          " the module that compiles it."
      )
    );

  @Test
  @DisplayName("a mapper no field provides fails the build naming map and the processor")
  void missingChainBeanFailsTheBuild() {
    fail("the application booted");
  }
}
