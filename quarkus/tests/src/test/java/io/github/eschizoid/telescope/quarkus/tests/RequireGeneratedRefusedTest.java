package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.quarkus.tests.Refusals.refusedWith;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.quarkus.tests.requiregen.PlainMappers;
import io.quarkus.test.QuarkusExtensionTest;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * With the {@code telescope.require-generated} system property set on the JVM, the extension
 * initialises every class the processor listed as holding {@code @Bridge} fields before the startup
 * event, so a mapper field there on the runtime path fails startup naming the field, the pair and
 * the fix, with no bean touching the class. The list here names a class whose field has no {@code
 * Bridge}, as no list the processor writes would, to reach the refusal with no generated bridge
 * missing.
 */
class RequireGeneratedRefusedTest {

  // The property is set on the JVM the tests share before the application is built, and cleared
  // by the after-all customizer, which runs once the application is closed whether it started or
  // not; an application expected to fail has its @AfterAll methods skipped.
  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(PlainMappers.class.getPackage())
        .addAsResource(new StringAsset(PlainMappers.class.getName() + "\n"), BridgeProvider.BRIDGE_FIELD_CLASSES)
    )
    .setBeforeAllCustomizer(() -> System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true"))
    .setAfterAllCustomizer(() -> System.clearProperty(BridgeRegistry.REQUIRE_GENERATED))
    .assertException(
      refusedWith(
        "telescope.require-generated is set, and the mapper field" +
          " io.github.eschizoid.telescope.quarkus.tests.requiregen.PlainMappers.PLAIN (Thing → ThingDto) would run" +
          " on the runtime path: the field has no @Bridge, so no bridge is generated from its rows. Add @Bridge to" +
          " the field, with telescope-codegen on the annotation processor path of the module that compiles it."
      )
    );

  @Test
  @DisplayName("a listed class's mapper field on the runtime path fails startup when generated code is required")
  void runtimeFieldFailsStartup() {
    fail("the application booted");
  }
}
