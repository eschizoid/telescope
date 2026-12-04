package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.quarkus.rest.TelescopeResponse;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeRestEndpoints;
import io.quarkus.builder.BuildContext;
import io.quarkus.builder.BuildStep;
import io.quarkus.core.deployment.service.impl.ServiceMetadataBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The service that hands the mapped bodies over runs before the service ArC fires the startup event
 * in only while a service of that name exists: a {@code before} naming a service no one defines is
 * dropped without a word, and the hand-over then races the startup event. The build here records
 * every void service the application defines, and the test fails, naming the ordering, when either
 * name is missing.
 */
class StartupOrderTest {

  // The build runs in a class loader of its own, so what it records reaches the test through a
  // system property.
  private static final String SERVICES = "startup-order.services";

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addClasses(Card.class, CardView.class, Cards.class))
    .addBuildChainCustomizer(chain ->
      chain
        .addBuildStep(
          new BuildStep() {
            @Override
            public void execute(final BuildContext context) {
              final var names = new ArrayList<String>();
              for (final var service : context.consumeMulti(ServiceMetadataBuildItem.class))
                if (service.serviceType() == Void.class) names.add(String.join("/", service.serviceNameParts()));
              System.setProperty(SERVICES, String.join(",", names));
              context.produce(new FeatureBuildItem("startup-order-capture"));
            }
          }
        )
        .consumes(ServiceMetadataBuildItem.class)
        .produces(FeatureBuildItem.class)
        .build()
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

  @Test
  @DisplayName(
    "the hand-over and the service it runs before are both defined, so the bodies are in place at the startup event"
  )
  void handOverRunsBeforeTheStartupEvent() {
    final var services = List.of(System.getProperty(SERVICES, "").split(","));
    assertThat(services)
      .as(
        "the hand-over service %s must run before %s, the service ArC fires the startup event in",
        TelescopeRestEndpoints.HAND_OVER,
        TelescopeRestEndpoints.STARTUP_EVENT
      )
      .contains(TelescopeRestEndpoints.HAND_OVER, TelescopeRestEndpoints.STARTUP_EVENT);
    given().get("/card").then().statusCode(200);
  }
}
