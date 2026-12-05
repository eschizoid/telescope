package io.github.eschizoid.telescope.quarkus;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.quarkus.rest.TelescopeEndpoints;
import io.quarkus.test.component.QuarkusComponentTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The endpoints bean, which every application holds, in an ArC container whose class path has no
 * Quarkus REST, as an application without it has: it is built and lists no body.
 */
@QuarkusComponentTest(TelescopeEndpoints.class)
class TelescopeEndpointsComponentTest {

  @Inject
  TelescopeEndpoints endpoints;

  @Test
  @DisplayName("without Quarkus REST on the class path the endpoints bean is built and lists no body")
  void builtWithoutQuarkusRest() {
    assertThat(Thread.currentThread().getContextClassLoader().getResource("jakarta/ws/rs/Path.class"))
      .as("Quarkus REST is not on this class path")
      .isNull();
    assertThat(endpoints.all()).isEmpty();
    assertThat(endpoints.toString()).isEqualTo("Mapped bodies and the mapper each converts through:");
  }
}
