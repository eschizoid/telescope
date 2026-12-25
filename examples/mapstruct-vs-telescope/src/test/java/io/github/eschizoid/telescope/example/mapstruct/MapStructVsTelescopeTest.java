package io.github.eschizoid.telescope.example.mapstruct;

import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Reports;
import io.github.eschizoid.telescope.example.mapstruct.domain.Customer;
import io.github.eschizoid.telescope.example.mapstruct.domain.LineItem;
import io.github.eschizoid.telescope.example.mapstruct.domain.Order;
import io.github.eschizoid.telescope.example.mapstruct.dto.CustomerDto;
import io.github.eschizoid.telescope.example.mapstruct.dto.OrderDto;
import io.github.eschizoid.telescope.example.mapstruct.mapstruct.OrderMapStructMapper;
import io.github.eschizoid.telescope.example.mapstruct.mapstruct.SilentDropMapper;
import io.github.eschizoid.telescope.example.mapstruct.mapstruct.StrictPolicyMapper;
import io.github.eschizoid.telescope.example.mapstruct.telescope.TelescopeMappings;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * The reproducible proof behind the slice README's head-to-head. Committed state is green: both
 * frameworks map identically. The footgun test pins MapStruct's default-policy silent drop of an
 * unmapped target permanently, so CI demonstrates it without anyone applying a rename by hand. The
 * rename divergence itself (telescope's method reference auto-refactors; MapStruct's stale
 * {@code @Mapping} string fails to compile) is a documented manual step in the README — a compile
 * failure can't also be a passing test.
 *
 * <p>Methods run in narrated order (Act 1 → bidirectional → footgun → Act 2 → Act 3) via
 * {@code @Order} (fully qualified at each site — the simple name collides with the domain {@code
 * Order} record), so the logged walkthrough reads as the README's story top-to-bottom rather than
 * JUnit's default hash order.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MapStructVsTelescopeTest {

  private static final Logger LOG = System.getLogger(MapStructVsTelescopeTest.class.getName());

  private static Order sampleOrder() {
    return new Order(
      "o-1",
      new Customer("Ada", "ada@example.com"),
      List.of(new LineItem("sku-1", 2, new BigDecimal("10.00")), new LineItem("sku-2", 1, new BigDecimal("5.00")))
    );
  }

  @Test
  @org.junit.jupiter.api.Order(1)
  @DisplayName("Act 1 baseline: MapStruct and telescope produce the identical OrderDto, rename and all")
  void bothFrameworksMapToTheSameDto() {
    final var order = sampleOrder();

    final var viaMapStruct = OrderMapStructMapper.INSTANCE.toDto(order);
    final var viaTelescope = TelescopeMappings.ORDER_MAPPER.forward(order);

    assertEquals(viaMapStruct, viaTelescope, "both frameworks map the same Order to the same OrderDto");
    assertEquals(
      "ada@example.com",
      viaTelescope.getCustomer().getContactEmail(),
      "the email -> contactEmail rename landed"
    );
    assertEquals(2, viaTelescope.getLines().size(), "the line-item collection recursed");
    log(
      "Act 1 — both frameworks produce the identical OrderDto (no strawman):",
      "MapStruct: " + viaMapStruct + "\ntelescope: " + viaTelescope
    );
  }

  @Test
  @org.junit.jupiter.api.Order(2)
  @DisplayName("telescope mapping is bidirectional for free — backward(forward(order)) == order")
  void telescopeMapperRoundTrips() {
    final var order = sampleOrder();
    final var roundTripped = TelescopeMappings.ORDER_MAPPER.backward(TelescopeMappings.ORDER_MAPPER.forward(order));
    assertEquals(order, roundTripped, "one mapper(...) value gives both directions; MapStruct needs a second method");
    log("Bidirectional for free — backward(forward(order)) == order:", roundTripped);
  }

  @Test
  @org.junit.jupiter.api.Order(3)
  @DisplayName("Unmapped-target footgun: MapStruct's default policy leaves a target with no source silently null")
  void mapStructSilentlyDropsUnmappedTarget() {
    final var dto = SilentDropMapper.INSTANCE.toContactDto(new Customer("Ada", "ada@example.com"));

    assertEquals("ada@example.com", dto.getContactEmail(), "the mapped field is fine");
    assertNull(
      dto.getRegion(),
      "default unmappedTargetPolicy=WARN compiles and nulls an unmapped target (a source rename is the separate case — a compile error)"
    );
    log(
      "Unmapped-target hazard — MapStruct's default policy warns at build, nulls at runtime:",
      "contactEmail = " + dto.getContactEmail() + "  |  region = " + dto.getRegion() + "  (warned-then-null)"
    );
  }

  @Test
  @org.junit.jupiter.api.Order(4)
  @DisplayName("Act 1b, the fair fight: unmappedTargetPolicy=ERROR forces the drop to be explicit")
  void mapStructStrictPolicyMakesTheDropExplicit() {
    // The same mapper shape under ReportingPolicy.ERROR does not compile until the unmapped
    // target gets an explicit decision (here: ignore = true). Serious MapStruct setups run this
    // config; the difference vs telescope's strict mapper(...) is the default, not the ceiling.
    final var dto = StrictPolicyMapper.INSTANCE.toContactDto(new Customer("Ada", "ada@example.com"));

    assertEquals("ada@example.com", dto.getContactEmail(), "the mapped field is fine");
    assertNull(dto.getRegion(), "the drop still happens — but it is written in source, reviewed, not silent");
    log(
      "The fair fight — MapStruct hardened with unmappedTargetPolicy=ERROR:",
      "the SilentDropMapper shape no longer compiles; the drop is an explicit ignore=true in source"
    );
  }

  @Test
  @org.junit.jupiter.api.Order(5)
  @DisplayName("Act 2: deep immutable update rebuilds the whole graph; the original is untouched")
  void deepUpdateRebuildsImmutably() {
    final var order = sampleOrder();

    final var taxed = TelescopeMappings.applyRate(order, new BigDecimal("2"));

    assertEquals(new BigDecimal("20.00"), taxed.lines().getFirst().price(), "every line price doubled");
    assertEquals(new BigDecimal("10.00"), taxed.lines().get(1).price(), "every line price doubled");
    assertNotSame(order, taxed, "a new Order graph is returned");
    assertEquals(
      new BigDecimal("10.00"),
      order.lines().getFirst().price(),
      "the original Order is unchanged — immutable update"
    );
    log(
      "Act 2 — deep immutable update rebuilds the graph, original untouched:",
      "before: " + order.lines() + "\nafter:  " + taxed.lines()
    );
  }

  @Test
  @org.junit.jupiter.api.Order(6)
  @DisplayName("Act 3: a field's mapper names the class it runs, and its rows explain and trace themselves")
  void introspectionExposesWhatTheMapperDoes() {
    final var order = sampleOrder();

    // The field's mapper says which code runs it: the class generated from its rows.
    final var declared = TelescopeMappings.CUSTOMER_MAPPER.explain();
    assertEquals(
      OpticNode.Runs.GENERATED,
      declared.declared().map(OpticNode.Declared::runs).orElse(null),
      () -> "the @Bridge field does not run its generated bridge:\n" + declared
    );
    assertTrue(declared.toString().contains("CustomerToCustomerDtoBridge"), declared::toString);
    log("Act 3 — CUSTOMER_MAPPER.explain() (which code runs the field):", declared);

    // The same rows built at run time list every pair they decide. The rename is a row of data
    // here, not a string inside generated OrderMapStructMapperImpl.java.
    final var report = Reports.of(
      Telescope.mapperForward(
        Customer.class,
        CustomerDto.class,
        to(Customer::email, CustomerDto::getContactEmail)
      ).explain()
    );
    assertFalse(report.isEmpty(), "the mapper describes its own structure");
    assertTrue(
      report
        .mapped()
        .stream()
        .anyMatch(m -> m.from().equals("email") && m.to().equals("contactEmail")),
      () -> "the email -> contactEmail rename is enumerable data, not opaque generated code:\n" + report
    );
    log("Act 3 — the same rows at run time, explain() (structure as data; MapStruct has no equivalent):", report);

    // Per-conversion values: the rows with the actual Order data filled in, whole graph deep.
    final var trace = Telescope.mapperForward(
      Order.class,
      OrderDto.class,
      to(Customer::email, CustomerDto::getContactEmail)
    )
      .trace(order)
      .toString();
    assertTrue(trace.contains("o-1"), () -> "the trace shows the real values flowing through:\n" + trace);
    log("Act 3 — the same rows at run time, trace(order) (per-conversion values, nested graph and all):", trace);
  }

  // Narrate what each act proves when the suite runs, through java.lang.System.Logger — the same
  // zero-dependency facade telescope logs its own mappings through — so `./gradlew test` reads as a
  // head-to-head walkthrough rather than a wall of green ticks.
  private static void log(final String heading, final Object body) {
    LOG.log(Level.INFO, () -> "\n" + heading + "\n" + body + "\n");
  }
}
