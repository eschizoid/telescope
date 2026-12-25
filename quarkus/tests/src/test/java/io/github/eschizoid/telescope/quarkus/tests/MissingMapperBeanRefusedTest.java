package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.quarkus.tests.nobean.NeedsMapper;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An injection point asking for a mapper no bean has as a type fails the build naming
 * {@code @Bridge} and the processor.
 */
class MissingMapperBeanRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addPackage(NeedsMapper.class.getPackage()))
    .assertException(
      refusedWith(
        "No bean of type TwoWayMapper<Change, Target> for parameter 'mapper' of" +
          " io.github.eschizoid.telescope.quarkus.tests.nobean.NeedsMapper constructor: telescope registers a bean" +
          " for each mapper field marked @Bridge that telescope-codegen compiled, and none was registered for" +
          " Change → Target. Mark the static final field holding it with @Bridge, and put telescope-codegen on the" +
          " annotation processor path of the module that compiles it."
      )
    );

  @Test
  @DisplayName("a mapper no field bean provides fails the build naming @Bridge and the processor")
  void missingMapperBeanFailsTheBuild() {
    fail("the application booted");
  }
}
