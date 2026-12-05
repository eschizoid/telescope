package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.quarkus.rest.TelescopeResponse;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeRestEndpoints;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import java.util.List;
import java.util.Map;
import java.util.logging.LogRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A method annotated with {@code @TelescopeResponse} whose mapping was not resolved at startup
 * answers 500 and names the method, and never writes the value it returned as it is. The
 * application here takes the bodies away before the startup event resolves them, which is what the
 * response filter meets if the bodies reach the runtime after the event.
 */
class UnresolvedResponseRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addClasses(Card.class, CardView.class, Cards.class, Forget.class))
    .setLogRecordPredicate(record -> record.getThrown() != null)
    .assertLogRecords(records ->
      assertThat(records)
        .extracting(LogRecord::getThrown)
        .anySatisfy(thrown ->
          assertThat(thrown)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageStartingWith("Cards#card: @TelescopeResponse has no mapping resolved at startup")
        )
    );

  public record Card(String holder, String token) {}

  public record CardView(String holder) {}

  @Path("/card")
  public static class Cards {

    @GET
    @TelescopeResponse(to = CardView.class)
    public Card card() {
      return new Card("Ada", "tok_4242");
    }
  }

  /** Runs ahead of every other startup observer and empties the bodies the build handed over. */
  @ApplicationScoped
  public static class Forget {

    void forget(@Observes @Priority(1) final StartupEvent event, final TelescopeRestEndpoints endpoints) {
      endpoints.found(List.of(), Map.of());
    }
  }

  @Test
  @DisplayName("a mapped response with no mapping resolved at startup answers 500 and never writes the unmapped value")
  void unresolvedResponseIsRefused() {
    final var body = given().get("/card").then().statusCode(500).extract().asString();
    assertThat(body).doesNotContain("tok_4242");
  }
}
