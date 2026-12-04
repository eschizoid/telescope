package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.quarkus.TelescopeMapperRegistry;
import io.github.eschizoid.telescope.quarkus.rest.TelescopeRequestBody;
import io.github.eschizoid.telescope.quarkus.rest.TelescopeResponse;
import io.github.eschizoid.telescope.quarkus.tests.services.Catalog;
import io.github.eschizoid.telescope.quarkus.tests.services.Line;
import io.github.eschizoid.telescope.quarkus.tests.services.LineChanges;
import io.github.eschizoid.telescope.quarkus.tests.services.LineView;
import io.github.eschizoid.telescope.quarkus.tests.services.ShopMappers;
import io.github.eschizoid.telescope.quarkus.tests.tags.Tag;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagCode;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagMappers;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagView;
import io.quarkus.arc.Arc;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.MediaType;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The extension registers a bean of each {@code @Bridge} field, of the field's own type and named
 * after it. A field whose rows call a service is bound to the application's bean of each service; a
 * resource injects it by its type or by the field's name, and a mapped body converts through the
 * bean of the field declaring its pair. Any other field's bean is the field's own value, built only
 * when something uses it, and a {@code Mapper} field's bean joins the registry.
 */
class FieldBeansTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addClasses(Lines.class, Intake.class, Catalogs.class)
      .addPackage(ShopMappers.class.getPackage())
      .addPackage(TagMappers.class.getPackage())
      .addAsServiceProvider(
        BridgeProvider.class.getName(),
        Stream.concat(Stream.of(ShopMappers.PROVIDERS), Stream.of(TagMappers.PROVIDERS)).toArray(String[]::new)
      )
  );

  @ApplicationScoped
  public static class Catalogs {

    @Produces
    @Singleton
    Catalog catalog() {
      return new Catalog(10);
    }
  }

  @Path("/lines")
  public static class Lines {

    private final EditMapper<LineChanges, Line> lines;

    Lines(final EditMapper<LineChanges, Line> lines) {
      this.lines = lines;
    }

    @GET
    @Path("/{sku}")
    @TelescopeResponse(to = LineView.class)
    public Line line(@PathParam("sku") final String sku) {
      return lines.forward(new LineChanges(sku));
    }
  }

  @Path("/intake")
  public static class Intake {

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public int add(@TelescopeRequestBody(from = LineChanges.class) final Line line) {
      return line.getPrice();
    }
  }

  @Inject
  @Named("ShopMappers.LINE")
  EditMapper<LineChanges, Line> named;

  @Inject
  ForwardMapper<Tag, TagView> tags;

  @Inject
  @Named("TagMappers.TAG")
  ForwardMapper<Tag, TagView> namedTags;

  @Inject
  TelescopeMapperRegistry registry;

  @Inject
  BeanManager beans;

  @Test
  @DisplayName("a resource injects the field's bound bean, and the mapped response converts through the field's bean")
  void boundBeansServe() {
    final var body = given().get("/lines/abc").then().statusCode(200).extract().asString();
    assertThat(body).isEqualTo("{\"sku\":\"abc\",\"price\":30,\"label\":\"L-abc\"}");
    assertThat(named.forward(new LineChanges("ab")).getPrice()).isEqualTo(20);
  }

  @Test
  @DisplayName("a request body whose pair an edit mapper field with services declares converts through its bean")
  void requestBodyThroughTheEditMapperField() {
    final var body = given()
      .contentType("application/json")
      .body("{\"sku\":\"abcd\"}")
      .post("/intake")
      .then()
      .statusCode(200)
      .extract()
      .asString();
    assertThat(body).isEqualTo("40");
  }

  @Test
  @DisplayName("a field calling no service is injected by its type or its name as the field's own value")
  void fieldCallingNoServiceIsItsOwnValue() {
    assertThat(tags).isSameAs(TagMappers.TAG);
    assertThat(namedTags).isSameAs(TagMappers.TAG);
    assertThat(tags.forward(new Tag("gift"))).isEqualTo(new TagView("gift"));
  }

  @Test
  @DisplayName("a Mapper field calling no service joins the registry as its own value")
  void mapperFieldJoinsTheRegistry() {
    assertThat(registry.get(TagView.class, TagCode.class)).isSameAs(TagMappers.CODE);
  }

  @Test
  @DisplayName("a field's bean first built on a thread whose context loader sees no provider still finds its own")
  void beanBuiltOnAnotherThread() throws InterruptedException {
    final var built = new AtomicReference<Object>();
    final var failed = new AtomicReference<Throwable>();
    final var thread = new Thread(() -> {
      try {
        built.set(Arc.container().instance("TagMappers.LATE").get());
      } catch (final Throwable e) {
        failed.set(e);
      }
    });
    thread.setContextClassLoader(new URLClassLoader(new URL[0], null));
    thread.start();
    thread.join();
    assertThat(failed.get()).isNull();
    assertThat(built.get()).isSameAs(TagMappers.LATE);
  }

  @Test
  @DisplayName("a field calling no service that nothing uses has a bean, which the container never builds")
  void unusedFieldBeanIsNeverBuilt() {
    assertThat(beans.getBeans("TagMappers.IDLE")).hasSize(1);
    final var built = Arc.container().getActiveContext(Singleton.class).getState().getContextualInstances();
    assertThat(
      built
        .keySet()
        .stream()
        .map(bean -> bean.getName())
    )
      .contains("ShopMappers.LINE")
      .doesNotContain("TagMappers.IDLE");
  }
}
