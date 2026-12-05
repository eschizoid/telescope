package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.introspection.EndpointMapper;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.quarkus.rest.TelescopeEndpoints;
import io.github.eschizoid.telescope.quarkus.rest.TelescopeRequestBody;
import io.github.eschizoid.telescope.quarkus.rest.TelescopeResponse;
import io.github.eschizoid.telescope.quarkus.tests.fixtures.Order;
import io.github.eschizoid.telescope.quarkus.tests.fixtures.OrderDto;
import io.github.eschizoid.telescope.quarkus.tests.fixtures.PlaceOrder;
import io.github.eschizoid.telescope.quarkus.tests.fixtures.PlaceOrderRequest;
import io.github.eschizoid.telescope.quarkus.tests.fixtures.Receipt;
import io.github.eschizoid.telescope.quarkus.tests.services.Catalog;
import io.github.eschizoid.telescope.quarkus.tests.services.Line;
import io.github.eschizoid.telescope.quarkus.tests.services.LineChanges;
import io.github.eschizoid.telescope.quarkus.tests.services.ShopMappers;
import io.github.eschizoid.telescope.quarkus.tests.tags.Tag;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagCode;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagMappers;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagView;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The block the extension logs at startup, naming the mapper each mapped body converts through, and
 * the bean that answers the same from a test: a field's bean, a field's bean bound to a service, a
 * {@code Mapper} field in the registry, a {@code Mapper} bean of the application's own, and a pair
 * no bean maps, which falls back to the same-name mapping.
 */
class TelescopeEndpointsTest {

  private static final String BLOCK = """
    Mapped bodies and the mapper each converts through:
      GET /codes Codes#code → TagMappers.CODE (TagView → TagCode, generated)
      POST /orders Orders#place(order) → RequestMappers.PLACE (PlaceOrderRequest → PlaceOrder, generated)
      POST /orders Orders#place → bean ReceiptMappers#receipts (Order → Receipt, runtime)
      GET /orders/{number} Orders#get → same-name mapping (Order → OrderDto, runtime)
      POST /orders/{number}/lines Orders#addLine(line) → ShopMappers.LINE (LineChanges → Line, generated, bound to \
    Catalog)
      GET /other/child,/parent/{n}/child Child#get → TagMappers.TAG (Tag → TagView, generated)
      GET /tags Tags#list → TagMappers.TAG (Tag → TagView, generated)
      GET /tags/{name} Tags#get → TagMappers.TAG (Tag → TagView, generated)
      PATCH /tags/{name} Tags#rename → TagMappers.TAG (Tag → TagView, generated)""";

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addClasses(
          Orders.class,
          Tags.class,
          CodeApi.class,
          Codes.class,
          Parent.class,
          OtherParent.class,
          Child.class,
          Catalogs.class
        )
        .addPackage(Order.class.getPackage())
        .addPackage(ShopMappers.class.getPackage())
        .addPackage(TagMappers.class.getPackage())
        .addAsServiceProvider(
          BridgeProvider.class.getName(),
          Stream.of(
            Stream.of(ShopMappers.PROVIDERS),
            Stream.of(TagMappers.PROVIDERS),
            Stream.of(PlaceOrderRequest.class.getName() + "ToPlaceOrderBridgeProvider")
          )
            .flatMap(each -> each)
            .toArray(String[]::new)
        )
    )
    .setLogRecordPredicate(record -> record.getLoggerName().equals(TelescopeEndpoints.class.getName()))
    .assertLogRecords(records -> {
      assertThat(records).extracting(LogRecord::getMessage).containsExactly(BLOCK);
      assertThat(records).extracting(LogRecord::getLevel).containsExactly(Level.INFO);
    });

  @ApplicationScoped
  public static class Catalogs {

    @Produces
    @Singleton
    Catalog catalog() {
      return new Catalog(10);
    }
  }

  @Path("/orders")
  public static class Orders {

    @POST
    @TelescopeResponse(to = Receipt.class)
    public Order place(@TelescopeRequestBody(from = PlaceOrderRequest.class) final PlaceOrder order) {
      return new Order("SO-1", order.customer(), 0);
    }

    @GET
    @Path("/{number}")
    @TelescopeResponse(to = OrderDto.class)
    public Order get(@PathParam("number") final String number) {
      return new Order(number, "Ada", 0);
    }

    @POST
    @Path("/{number}/lines")
    public int addLine(
      @PathParam("number") final String number,
      @TelescopeRequestBody(from = LineChanges.class) final Line line
    ) {
      return line.getPrice();
    }
  }

  @Path("/tags/")
  public static class Tags {

    @GET
    @TelescopeResponse(to = TagView.class)
    public List<Tag> list() {
      return List.of();
    }

    @GET
    @Path("{name}")
    @TelescopeResponse(to = TagView.class)
    public Tag get(@PathParam("name") final String name) {
      return new Tag(name);
    }

    @PATCH
    @Path("/{name}/")
    @TelescopeResponse(to = TagView.class)
    public Tag rename(@PathParam("name") final String name, final String to) {
      return new Tag(to);
    }
  }

  /**
   * A resource whose mapped method an interface declares, so the line names the class routing it.
   */
  @Path("/codes")
  public interface CodeApi {
    @GET
    @TelescopeResponse(to = TagCode.class)
    TagView code();
  }

  public static class Codes implements CodeApi {

    @Override
    public TagView code() {
      return new TagView("c");
    }
  }

  /** A locator, so the sub-resource's mapped method is served under the locator's path. */
  @Path("/parent")
  public static class Parent {

    @Path("/{n}/child")
    public Child child() {
      return new Child();
    }
  }

  /** A second locator returning the same sub-resource, which is then served under both paths. */
  @Path("/other")
  public static class OtherParent {

    @Path("/child")
    public Child child() {
      return new Child();
    }
  }

  public static class Child {

    @GET
    @TelescopeResponse(to = TagView.class)
    public Tag get() {
      return new Tag("child");
    }
  }

  @Inject
  TelescopeEndpoints endpoints;

  @Test
  @DisplayName("the endpoints bean lists each mapped body with the mapper it converts through, as the block's lines")
  void listsEachBodyWithItsMapper() {
    assertThat(endpoints.toString()).isEqualTo(BLOCK);
    assertThat(endpoints.all())
      .filteredOn(each -> each.direction() == EndpointMapper.Direction.REQUEST)
      .filteredOn(each -> each.paths().equals(List.of("/orders/{number}/lines")))
      .containsExactly(
        new EndpointMapper(
          List.of("POST"),
          List.of("/orders/{number}/lines"),
          "Orders#addLine",
          "line",
          EndpointMapper.Direction.REQUEST,
          LineChanges.class,
          Line.class,
          EndpointMapper.Kind.FIELD,
          "ShopMappers.LINE",
          OpticNode.Runs.GENERATED,
          List.of(Catalog.class)
        )
      );
  }
}
