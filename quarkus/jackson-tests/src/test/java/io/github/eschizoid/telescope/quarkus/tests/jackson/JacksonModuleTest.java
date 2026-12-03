package io.github.eschizoid.telescope.quarkus.tests.jackson;

import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.jackson.TelescopeModule;
import io.github.eschizoid.telescope.quarkus.jackson.TelescopeModuleCustomizer;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.http.ContentType;
import jakarta.annotation.Priority;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.databind.json.JsonMapper;

/**
 * telescope-jackson's module in the {@code JsonMapper} Quarkus builds: it carries the mappers the
 * customizer beans add, highest priority first, and Quarkus REST reads and writes each domain type
 * in its wire shape. A {@code Mapper} bean no customizer names changes nothing.
 */
class JacksonModuleTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar.addClasses(
      TicketWire.class,
      Ticket.class,
      NoteWire.class,
      Note.class,
      Receipt.class,
      Customizers.class,
      Tickets.class
    )
  );

  /** A ticket as the API writes it. */
  public record TicketWire(String subject) {}

  /** A ticket as the service holds it. */
  public record Ticket(String title) {}

  /** A note as the API writes it. */
  public record NoteWire(String text) {}

  /** A note as the service holds it. */
  public record Note(String body) {}

  /** A receipt, which only a mapper bean no customizer names converts. */
  public record Receipt(String buyer) {}

  static final Mapper<TicketWire, Ticket> TICKETS = Telescope.mapper(
    TicketWire.class,
    Ticket.class,
    to(TicketWire::subject, Ticket::title)
  );

  static final Mapper<NoteWire, Note> NOTES = Telescope.mapper(
    NoteWire.class,
    Note.class,
    to(NoteWire::text, Note::body)
  );

  static final Mapper<TicketWire, Receipt> RECEIPTS = Telescope.mapper(
    TicketWire.class,
    Receipt.class,
    to(TicketWire::subject, Receipt::buyer)
  );

  /** Declared lowest priority first, so priority, not declaration order, decides. */
  @Singleton
  public static class Customizers {

    @Produces
    @Priority(1)
    TelescopeModuleCustomizer notes() {
      return module -> module.add(NOTES);
    }

    @Produces
    @Priority(2)
    TelescopeModuleCustomizer tickets() {
      return module -> module.add(TICKETS);
    }

    @Produces
    Mapper<TicketWire, Receipt> receipts() {
      return RECEIPTS;
    }
  }

  @Path("/tickets")
  public static class Tickets {

    @POST
    @Consumes("application/json")
    public Note open(final Ticket ticket) {
      return new Note("opened " + ticket.title());
    }

    @GET
    public Receipt receipt() {
      return new Receipt("Ada");
    }
  }

  @Inject
  JsonMapper json;

  @Test
  @DisplayName("the JsonMapper carries one module with the mappers the customizers add, highest priority first")
  void customizersNameTheMappers() {
    final var modules = json.registeredModules().stream().filter(TelescopeModule.class::isInstance).toList();
    assertThat(modules).hasSize(1);
    assertThat(((TelescopeModule) modules.getFirst()).mappers()).containsExactly(TICKETS, NOTES);
  }

  @Test
  @DisplayName("Quarkus REST reads a request body and writes a response in the wire shape of their mappers")
  void restReadsAndWritesTheWireShape() {
    final var body = given()
      .contentType(ContentType.JSON)
      .body(Map.of("subject", "printer"))
      .post("/tickets")
      .then()
      .statusCode(200)
      .extract()
      .asString();
    assertThat(body).isEqualTo("{\"text\":\"opened printer\"}");
  }

  @Test
  @DisplayName("a Mapper bean no customizer names does not change how Jackson writes its domain type")
  void mapperBeansAreNotRegisteredOnTheirOwn() {
    final var body = given().get("/tickets").then().statusCode(200).extract().asString();
    assertThat(body).isEqualTo("{\"buyer\":\"Ada\"}");
  }
}
