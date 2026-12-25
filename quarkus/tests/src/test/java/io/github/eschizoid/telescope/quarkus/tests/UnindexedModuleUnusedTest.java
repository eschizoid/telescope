package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.quarkus.tests.unindexed.Unrelated;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.spi.Bean;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.inject.Inject;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An application asking for none of the mappers a module of its own declares, one of which asks a
 * bean the application does not declare, boots with no bean of any of them, and so builds none and
 * looks up no service.
 */
class UnindexedModuleUnusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar.addClasses(Unrelated.class)
  );

  @Inject
  Unrelated unrelated;

  @Inject
  BeanManager beans;

  @Test
  @DisplayName(
    "a module's mappers nothing asks for register no bean, and a service of theirs with no bean fails nothing"
  )
  void unusedMappersRegisterNoBean() {
    assertThat(unrelated.name()).isEqualTo("unrelated");
    assertThat(
      beans.getBeans(Object.class, Any.Literal.INSTANCE).stream().map(Bean::getName).filter(Objects::nonNull)
    ).noneMatch(
      name ->
        name.startsWith("StockMappers.") ||
        name.startsWith("PricingMappers.") ||
        name.startsWith("IdleMappers.") ||
        name.startsWith("RackMappers.") ||
        name.startsWith("CrateMappers.")
    );
  }
}
