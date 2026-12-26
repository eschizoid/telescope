package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.fixtures.Order;
import io.github.eschizoid.telescope.quarkus.tests.fixtures.PlaceOrderRequest;
import io.github.eschizoid.telescope.quarkus.tests.fixtures.SummaryMappers;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.StockMappers;
import io.quarkus.builder.BuildContext;
import io.quarkus.builder.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ServiceProviderBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * What the build registers for a native image, so every mapper field's bean runs its generated code
 * there: every telescope service provider, which ServiceLoader finds only when registered, and the
 * generated bridge holders of {@code @Bridge} fields, which {@code Telescope.mapperForward} finds
 * by name. A field of a module that carries no index is registered as one of the application's own.
 * The registrations are read off the build, so the test runs on the JVM.
 */
class NativeRegistrationTest {

  // The build runs in a class loader of its own, so what it registers reaches the test through
  // system properties, which both loaders share. The names stay outside the telescope prefix, which
  // the extension's configuration mapping validates.
  private static final String PROVIDERS = "registration-capture.providers";
  private static final String CLASSES = "registration-capture.classes";

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar.addPackage(Order.class.getPackage()).addAsResource("META-INF/services/" + BridgeProvider.class.getName())
    )
    .addBuildChainCustomizer(chain ->
      chain
        .addBuildStep(
          new BuildStep() {
            @Override
            public void execute(final BuildContext context) {
              final var classes = new ArrayList<String>();
              for (final var item : context.consumeMulti(ReflectiveClassBuildItem.class))
                classes.addAll(item.getClassNames());
              final var providers = new ArrayList<String>();
              for (final var item : context.consumeMulti(ServiceProviderBuildItem.class))
                providers.addAll(item.providers());
              System.setProperty(CLASSES, String.join(",", classes));
              System.setProperty(PROVIDERS, String.join(",", providers));
              context.produce(new FeatureBuildItem("registration-capture"));
            }
          }
        )
        .consumes(ReflectiveClassBuildItem.class)
        .consumes(ServiceProviderBuildItem.class)
        .produces(FeatureBuildItem.class)
        .build()
    );

  private static List<String> registered(final String property) {
    return List.of(System.getProperty(property, "").split(","));
  }

  @Test
  @DisplayName("a generated bridge holder is registered with its fields, so Telescope.mapperForward finds it by name")
  void bridgeHoldersAreRegistered() {
    assertThat(registered(CLASSES)).contains(PlaceOrderRequest.class.getName() + "ToPlaceOrderBridge");
  }

  @Test
  @DisplayName(
    "each generated provider is registered, so a mapper field finds its generated code through ServiceLoader"
  )
  void providersAreRegistered() {
    assertThat(registered(PROVIDERS)).contains(SummaryMappers.class.getName() + "_SUMMARYProvider");
  }

  @Test
  @DisplayName(
    "a field of a module that carries no index has its provider and its class registered, as one of the" +
      " application's own"
  )
  void anUnindexedModulesFieldIsRegistered() {
    assertThat(registered(PROVIDERS)).contains(StockMappers.class.getName() + "_BINProvider");
    assertThat(registered(CLASSES)).contains(StockMappers.class.getName());
  }
}
