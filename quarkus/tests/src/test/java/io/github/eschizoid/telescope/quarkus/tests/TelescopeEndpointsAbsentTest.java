package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.quarkus.rest.TelescopeEndpoints;
import io.quarkus.arc.Arc;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * An application with no mapped body starts with the endpoints bean, which lists none, and logs no
 * block.
 */
class TelescopeEndpointsAbsentTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addClasses(Plain.class))
    .setLogRecordPredicate(record -> record.getLoggerName().equals(TelescopeEndpoints.class.getName()))
    .assertLogRecords(records -> assertThat(records).isEmpty());

  @Path("/plain")
  public static class Plain {

    @GET
    public String plain() {
      return "plain";
    }
  }

  @Test
  @DisplayName("with no mapped body the endpoints bean is found by lookup and lists none")
  void listsNone() {
    final var endpoints = Arc.container().instance(TelescopeEndpoints.class).get();
    assertThat(endpoints.all()).isEmpty();
  }
}
