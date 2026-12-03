package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.databind.json.JsonMapper;

/**
 * An application with the Quarkus Jackson extension and no telescope-jackson starts, and its {@code
 * JsonMapper} is built and writes JSON with no telescope module in it.
 */
class JacksonModuleAbsentTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar.addClasses(Ticket.class, Tickets.class)
  );

  /** A ticket, written as it is. */
  public record Ticket(String title) {}

  @Path("/tickets")
  public static class Tickets {

    @GET
    public Ticket ticket() {
      return new Ticket("printer");
    }
  }

  @Inject
  JsonMapper json;

  @Test
  @DisplayName("without telescope-jackson the JsonMapper is built, writes JSON, and holds no telescope module")
  void startsWithoutTelescopeJackson() {
    assertThat(Thread.currentThread().getContextClassLoader().getResource("io/github/eschizoid/telescope/jackson"))
      .as("telescope-jackson is not in this application")
      .isNull();
    final var body = given().get("/tickets").then().statusCode(200).extract().asString();
    assertThat(body).isEqualTo("{\"title\":\"printer\"}");
    assertThat(json.registeredModules()).noneMatch(module ->
      module.getClass().getName().startsWith("io.github.eschizoid.telescope")
    );
  }
}
