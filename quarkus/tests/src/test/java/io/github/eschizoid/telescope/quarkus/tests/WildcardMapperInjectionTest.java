package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.quarkus.tests.wildcard.TakesWildcard;
import io.github.eschizoid.telescope.quarkus.tests.wildcard.ThingMappers.Thing;
import io.github.eschizoid.telescope.quarkus.tests.wildcard.ThingMappers.ThingDto;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An injection point whose mapper type has a wildcard argument takes a bean whose type is
 * assignable to it, so the extension's report of a missing mapper bean does not fail the build for
 * it.
 */
class WildcardMapperInjectionTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar.addPackage(TakesWildcard.class.getPackage())
  );

  @Inject
  TakesWildcard takes;

  @Test
  @DisplayName("a wildcard mapper injection point takes the bean its type is assignable from")
  void aWildcardPointTakesTheAssignableBean() {
    assertThat(takes.view(new Thing("ada"))).isEqualTo(new ThingDto("ada"));
  }
}
