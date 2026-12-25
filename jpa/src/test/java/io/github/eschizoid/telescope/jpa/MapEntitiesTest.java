package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.Telescope.map;
import static io.github.eschizoid.telescope.mapping.Mapping.compute;
import static io.github.eschizoid.telescope.mapping.Mapping.service;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Catalog;
import io.github.eschizoid.telescope.jpa.fixtures.apply.LineEdit;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewLine;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewOrder;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Order;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderLine;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderMappers;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Store;
import jakarta.persistence.EntityManager;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A mapper of {@code map(...).to(...)} building new entities, on both paths: a generated identifier
 * and a version need no word and are left to the provider, each new line points back at its order,
 * a customer sent by identifier becomes a reference made with no query, and building and persisting
 * an order issues no statement more than the mapper of {@code edits(...)} building the same order.
 */
class MapEntitiesTest {

  /** The same mappers, held by a nested class, so they run on the runtime path. */
  static final class Runtime {

    static final Mapper<NewLine, OrderLine> NEW_LINE = map(NewLine.class)
      .to(OrderLine.class)
      .set(OrderLine::getUnitPrice)
      .using(Catalog::quote);

    static final Mapper<NewOrder, Order> NEW_ORDER = map(NewOrder.class)
      .to(Order.class)
      .each(Order::getLines, NEW_LINE);

    static final Mapper<LineEdit, OrderLine> COPIED_LINE = map(LineEdit.class)
      .to(OrderLine.class)
      .set(OrderLine::getUnitPrice)
      .using(Catalog::price);
  }

  /**
   * The mappers of {@code edits(...)} for the same pairs, whose statements the build is held to.
   */
  static final class Edits {

    static final EditMapper<NewLine, OrderLine> LINE = edits(
      NewLine.class,
      OrderLine.class,
      compute(OrderLine::getUnitPrice, service(Catalog::quote))
    );

    static final EditMapper<NewOrder, Order> ORDER = edits(NewOrder.class, Order.class);
  }

  private static final Catalog CATALOG = new Catalog();
  private static Store store;

  @BeforeAll
  static void open() {
    store = Store.open("map-entities");
  }

  @AfterAll
  static void close() {
    store.close();
  }

  private static Map<String, Mapper<NewOrder, Order>> paths() {
    final var paths = new LinkedHashMap<String, Mapper<NewOrder, Order>>();
    paths.put("generated", OrderMappers.NEW_ORDER);
    paths.put("runtime", Runtime.NEW_ORDER);
    return paths;
  }

  private static String lines(final Order order) {
    return order.getLines().toString().replaceAll("\\d+:", "#:");
  }

  /**
   * Builds an order through {@code build} and persists it, in a session of its own; answers its id,
   * the statements the build, the persist and the flush issue, the entities they load and the
   * entities they insert.
   */
  private static long[] place(final Function<EntityManager, Order> build) {
    return store.inSession(session -> {
      store.statistics().clear();
      final var order = build.apply(session);
      session.persist(order);
      session.flush();
      final var statistics = store.statistics();
      return new long[] {
        order.getId(),
        statistics.getPrepareStatementCount(),
        statistics.getEntityLoadCount(),
        statistics.getEntityInsertCount(),
      };
    });
  }

  @Test
  @DisplayName("the shop's mappers run their generated code, and the nested ones the runtime path")
  void eachPathRunsItsOwn() {
    assertEquals(OpticNode.Runs.GENERATED, OrderMappers.NEW_ORDER.explain().declared().orElseThrow().runs());
    // Inside a native image a chain no processor compiled records no declaration.
    assertEquals(
      OpticNode.Runs.RUNTIME,
      Runtime.NEW_ORDER.explain().declared().map(OpticNode.Declared::runs).orElse(OpticNode.Runs.RUNTIME)
    );
  }

  @Test
  @DisplayName(
    "a new order is built with no identifier or version, its lines pointing back at it and its customer a reference," +
      " for no statement more than edits"
  )
  void placeOrder() {
    final var ids = store.seed();
    final var lines = List.of(new NewLine("mug", 2), new NewLine("tea", 1));
    // Each sequence the provider draws identifiers from is read once for a block of them, so the
    // first build is left uncounted and edits is counted right before each path.
    place(session -> Edits.ORDER.with(CATALOG, session).forward(new NewOrder("B-0", "2 Side St", ids[5], lines)));
    for (final var path : paths().entrySet()) {
      final var edits = place(session ->
        Edits.ORDER.with(CATALOG, session).forward(new NewOrder("E-" + path.getKey(), "2 Side St", ids[5], lines))
      );
      final var placed = place(session -> {
        final var order = path
          .getValue()
          .with(CATALOG, session)
          .map(new NewOrder("M-" + path.getKey(), "2 Side St", ids[5], lines));
        assertNull(order.getId(), path.getKey() + ": the identifier is the provider's");
        assertNull(order.getVersion(), path.getKey() + ": the version is the provider's");
        for (final var line : order.getLines()) assertSame(order, line.getOrder(), path.getKey());
        return order;
      });
      final var stored = store.stored(placed[0]);
      assertEquals("[#:mugx2@4.50, #:teax1@3.00]", lines(stored), path.getKey());
      assertEquals("bo", stored.getCustomer().getName(), path.getKey());
      assertEquals(0L, stored.getVersion(), path.getKey());
      assertEquals(0L, placed[2], path.getKey() + ": the customer is a reference, not loaded");
      assertEquals(3L, placed[3], path.getKey() + ": the order and its two lines inserted");
      assertEquals(edits[1], placed[1], path.getKey() + ": no statement more than edits");
      assertEquals(4L, placed[1], path.getKey() + ": three inserts, and the query checking the customer exists");
    }
  }

  @Test
  @DisplayName("an identifier the source sends under the generated identifier's name is not written")
  void sentIdentifierLeftToTheProvider() {
    final var paths = new LinkedHashMap<String, Mapper<LineEdit, OrderLine>>();
    paths.put("generated", OrderMappers.COPIED_LINE);
    paths.put("runtime", Runtime.COPIED_LINE);
    for (final var path : paths.entrySet()) {
      final var line = path.getValue().with(CATALOG).map(new LineEdit(7L, "mug", 2));
      assertNull(line.getId(), path.getKey());
      assertEquals("null:mugx2@4.50", line.toString(), path.getKey());
    }
  }

  @Test
  @DisplayName("a customer id naming no customer is refused before the order is built")
  void missingCustomerRefused() {
    for (final var path : paths().entrySet()) {
      final var refused = store.inSession(session ->
        assertThrows(RefusedValueException.class, () ->
          path.getValue().with(CATALOG, session).map(new NewOrder("C-1", "1 Main St", 999L, List.of()))
        )
      );
      assertEquals("customer: no Customer has this id", refused.getMessage(), path.getKey());
    }
  }

  @Test
  @DisplayName("a line the catalog refuses is refused by its position, as a client is told")
  void refusedLineLocated() {
    for (final var path : paths().entrySet()) {
      final var refused = store.inSession(session ->
        assertThrows(RefusedValueException.class, () ->
          path
            .getValue()
            .with(CATALOG, session)
            .map(new NewOrder("D-1", "1 Main St", null, List.of(new NewLine("mug", 1), new NewLine("pen", 1))))
        )
      );
      assertEquals("lines[1].sku: no product with SKU pen", refused.getMessage(), path.getKey());
    }
  }

  @Test
  @DisplayName("a mapper that makes a reference needs an EntityManager, before the services of the mappers it names")
  void needsAnEntityManager() {
    for (final var path : paths().entrySet()) {
      assertEquals(List.of(EntityManager.class, Catalog.class), path.getValue().needs(), path.getKey());
    }
  }
}
