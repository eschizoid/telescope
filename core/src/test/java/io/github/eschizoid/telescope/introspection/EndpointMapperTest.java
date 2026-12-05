package io.github.eschizoid.telescope.introspection;

import static io.github.eschizoid.telescope.introspection.EndpointMapper.Direction.REQUEST;
import static io.github.eschizoid.telescope.introspection.EndpointMapper.Direction.RESPONSE;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.bridgecarrier.CarrierSrc;
import io.github.eschizoid.telescope.bridgecarrier.CarrierTgt;
import io.github.eschizoid.telescope.bridgecarrier.wiring.CarrierDef;
import io.github.eschizoid.telescope.containerparity.CopySetSrc;
import io.github.eschizoid.telescope.containerparity.CopySetTgt;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The line a container integration logs for each mapped body, and how it names the mapper the body
 * converts through: a {@code @Bridge} field by its bean's name, a {@code Mapper} bean of the
 * application's own, a mapper a registry holds with no name, the generated bridge a pair with no
 * bean falls back to, or the same-name mapping.
 */
class EndpointMapperTest {

  record Plain(String name) {}

  record PlainDto(String name) {}

  private static final EndpointMapper.Resolution RESOLUTION = EndpointMapper.resolution(
    EndpointMapperTest.class.getClassLoader()
  );

  private static final List<String> GET = List.of("GET");

  @Test
  @DisplayName("a pair with no bean and no generated bridge is the same-name mapping, on the runtime path")
  void sameNameFallback() {
    final var endpoint = RESOLUTION.ofFallback(
      GET,
      List.of("/plain"),
      "PlainApi#get",
      "",
      RESPONSE,
      Plain.class,
      PlainDto.class
    );
    assertEquals("GET /plain PlainApi#get → same-name mapping (Plain → PlainDto, runtime)", endpoint.toString());
    assertEquals(EndpointMapper.Kind.SAME_NAME, endpoint.kind());
    assertEquals("", endpoint.name());
  }

  @Test
  @DisplayName("a pair with no bean falls back to the bridge a @Bridge on its source generated, named by its class")
  void bridgeBesideTheSource() {
    final var endpoint = RESOLUTION.ofFallback(
      GET,
      List.of("/sets"),
      "SetApi#get",
      "",
      RESPONSE,
      CopySetSrc.class,
      CopySetTgt.class
    );
    assertEquals("GET /sets SetApi#get → CopySetSrcBridge (CopySetSrc → CopySetTgt, generated)", endpoint.toString());
    assertEquals(EndpointMapper.Kind.BRIDGE, endpoint.kind());
  }

  @Test
  @DisplayName("a pair with no bean falls back to the bridge a provider registers for it, named by its class")
  void bridgeARegisteredProviderHolds() {
    assertEquals(
      "GET /carriers CarrierApi#get → CarrierSrcToCarrierTgtBridge (CarrierSrc → CarrierTgt, generated)",
      RESOLUTION.ofFallback(
        GET,
        List.of("/carriers"),
        "CarrierApi#get",
        "",
        RESPONSE,
        CarrierSrc.class,
        CarrierTgt.class
      ).toString()
    );
  }

  @Test
  @DisplayName("a Mapper bean named after a @Bridge field is that field, running the bridge it generated")
  void beanNamedAfterAField() {
    final var put = List.of("PUT");
    final var endpoint = RESOLUTION.ofBean(
      put,
      List.of("/carriers"),
      "CarrierApi#put",
      "carrier",
      REQUEST,
      CarrierDef.TGT,
      "CarrierDef.TGT"
    );
    assertEquals(
      "PUT /carriers CarrierApi#put(carrier) → CarrierDef.TGT (CarrierSrc → CarrierTgt, generated)",
      endpoint.toString()
    );
    assertEquals(
      endpoint,
      RESOLUTION.ofField(
        put,
        List.of("/carriers"),
        "CarrierApi#put",
        "carrier",
        REQUEST,
        RESOLUTION.field(CarrierSrc.class, CarrierTgt.class),
        "CarrierDef.TGT"
      )
    );
    assertEquals(EndpointMapper.Kind.FIELD, endpoint.kind());
  }

  @Test
  @DisplayName(
    "a Mapper bean of the application's own is named by its bean name, and one a registry holds with no name says so"
  )
  void ownMapperBean() {
    final var own = Telescope.mapper(Plain.class, PlainDto.class);
    assertEquals(
      "GET /plain PlainApi#get → bean plainDto (Plain → PlainDto, runtime)",
      RESOLUTION.ofBean(GET, List.of("/plain"), "PlainApi#get", "", RESPONSE, own, "plainDto").toString()
    );
    final var unnamed = RESOLUTION.ofBean(GET, List.of("/plain"), "PlainApi#get", "", RESPONSE, own, null);
    assertEquals(
      "GET /plain PlainApi#get → a Mapper the registry holds (Plain → PlainDto, runtime)",
      unnamed.toString()
    );
    assertEquals(EndpointMapper.Kind.REGISTRY, unnamed.kind());
  }

  @Test
  @DisplayName(
    "the report lists bodies by path, then HTTP method, then handler, a request body before its handler's response," +
      " and a handler routed by every method as *, after the named methods"
  )
  void reportOrder() {
    final var endpoints = new ArrayList<>(
      List.of(
        line(List.of("PATCH"), "/orders/{number}", "Api#change", "", RESPONSE),
        line(List.of(), "/orders", "Api#any", "", RESPONSE),
        line(List.of("POST"), "/orders", "Api#create", "", RESPONSE),
        line(List.of("DELETE"), "/orders/{number}", "Api#delete", "", RESPONSE),
        line(List.of("POST"), "/orders", "Api#create", "order", REQUEST),
        line(GET, "/orders/{number}", "Api#get", "", RESPONSE),
        line(GET, "/orders", "Api#list", "", RESPONSE)
      )
    );
    endpoints.sort(EndpointMapper.ROUTE_ORDER);
    assertEquals(
      """
      Mapped bodies and the mapper each converts through:
        GET /orders Api#list → same-name mapping (Plain → PlainDto, runtime)
        POST /orders Api#create(order) → same-name mapping (Plain → PlainDto, runtime)
        POST /orders Api#create → same-name mapping (Plain → PlainDto, runtime)
        * /orders Api#any → same-name mapping (Plain → PlainDto, runtime)
        GET /orders/{number} Api#get → same-name mapping (Plain → PlainDto, runtime)
        PATCH /orders/{number} Api#change → same-name mapping (Plain → PlainDto, runtime)
        DELETE /orders/{number} Api#delete → same-name mapping (Plain → PlainDto, runtime)""",
      EndpointMapper.report(endpoints)
    );
  }

  @Test
  @DisplayName("a body served under several paths lists each, and the line separates them with commas")
  void severalPaths() {
    final var endpoint = RESOLUTION.ofFallback(
      GET,
      List.of("/a/child", "/b/child"),
      "Child#get",
      "",
      RESPONSE,
      Plain.class,
      PlainDto.class
    );
    assertEquals(List.of("/a/child", "/b/child"), endpoint.paths());
    assertEquals(
      "GET /a/child,/b/child Child#get → same-name mapping (Plain → PlainDto, runtime)",
      endpoint.toString()
    );
  }

  private static EndpointMapper line(
    final List<String> methods,
    final String path,
    final String handler,
    final String parameter,
    final EndpointMapper.Direction direction
  ) {
    return RESOLUTION.ofFallback(methods, List.of(path), handler, parameter, direction, Plain.class, PlainDto.class);
  }
}
