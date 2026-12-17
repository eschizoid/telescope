package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.requiregen.PlainMappers;
import io.quarkus.builder.BuildContext;
import io.quarkus.builder.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import java.util.ArrayList;
import java.util.List;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * Each class the processor listed is registered for reflection, the class alone, so the startup
 * initialisation the {@code telescope.require-generated} switch turns on finds it by name in a
 * native executable too.
 */
class RecordedClassesRegisteredTest {

  // The build runs in a class loader of its own, so what it records reaches the test through a
  // system property.
  private static final String REGISTERED = "recorded-classes.registered";

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(PlainMappers.class.getPackage())
        .addAsResource(new StringAsset(PlainMappers.class.getName() + "\n"), BridgeProvider.BRIDGE_FIELD_CLASSES)
    )
    .addBuildChainCustomizer(chain ->
      chain
        .addBuildStep(
          new BuildStep() {
            @Override
            public void execute(final BuildContext context) {
              final var names = new ArrayList<String>();
              for (final var item : context.consumeMulti(ReflectiveClassBuildItem.class)) {
                if (!item.isConstructors() && !item.isMethods() && !item.isFields()) names.addAll(item.getClassNames());
              }
              System.setProperty(REGISTERED, String.join(",", names));
              context.produce(new FeatureBuildItem("recorded-classes-capture"));
            }
          }
        )
        .consumes(ReflectiveClassBuildItem.class)
        .produces(FeatureBuildItem.class)
        .build()
    )
    .setAfterAllCustomizer(() -> System.clearProperty(REGISTERED));

  @Test
  @DisplayName("a class the processor listed is registered for reflection, with none of its members")
  void aListedClassIsRegistered() {
    assertThat(List.of(System.getProperty(REGISTERED, "").split(","))).contains(PlainMappers.class.getName());
  }
}
