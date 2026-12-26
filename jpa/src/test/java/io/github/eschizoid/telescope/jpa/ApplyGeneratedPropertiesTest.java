package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Crate;
import io.github.eschizoid.telescope.jpa.fixtures.apply.CrateCopy;
import io.github.eschizoid.telescope.jpa.fixtures.apply.GeneratedMappers;
import io.github.eschizoid.telescope.jpa.fixtures.apply.LineEdit;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Order;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderLine;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Prober;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Store;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What the persistence provider generates is never written, on both paths: an identifier and a
 * version a source sends are left out of what a mapper of {@code map(...).to(...)} builds, also
 * when a bean builds it while an updater is changing an order, and the updater still matches the
 * held line by its identifier.
 */
class ApplyGeneratedPropertiesTest {

  /** The same mappers, held by a nested class, so they run on the runtime path. */
  static final class Runtime {

    static final Mapper<CrateCopy, Crate> CRATE_COPY = map(CrateCopy.class)
      .to(Crate.class)
      .set(Crate::getSlots)
      .to(null);

    static final Updater<LineEdit, OrderLine> PROBED_LINE = apply(LineEdit.class)
      .to(OrderLine.class)
      .matching(OrderLine::getId)
      .setOnce(OrderLine::getUnitPrice)
      .fromService(Prober::price);

    static final Updater<OrderChanges, Order> PROBED_ORDER = apply(OrderChanges.class)
      .to(Order.class)
      .each(Order::getLines, PROBED_LINE)
      .protect(Order::getNumber);
  }

  private static Store store;

  @BeforeAll
  static void open() {
    store = Store.open("apply-generated-properties");
  }

  @AfterAll
  static void close() {
    store.close();
  }

  @Test
  @DisplayName("a crate built from a copy sending an identifier and a version takes neither")
  void aSentIdentifierAndVersionAreNotWritten() {
    for (final var path : Map.of("generated", GeneratedMappers.CRATE_COPY, "runtime", Runtime.CRATE_COPY).entrySet()) {
      final var crate = path.getValue().map(new CrateCopy(7L, 9L, Map.of("dark", "on")));
      assertNull(crate.getId(), path.getKey());
      assertNull(crate.getVersion(), path.getKey());
      assertEquals(Map.of("dark", "on"), crate.getLabels(), path.getKey());
    }
  }

  @Test
  @DisplayName(
    "a line a bean builds while an updater adds one to an order takes no identifier, and the held line sent by id is" +
      " still matched"
  )
  void aMapperCalledDuringAnUpdateWritesNoGeneratedProperty() {
    for (final var path : Map.of(
      "generated",
      GeneratedMappers.PROBED_ORDER,
      "runtime",
      Runtime.PROBED_ORDER
    ).entrySet()) {
      final var ids = store.seed();
      final var prober = new Prober();
      store.withOrder(
        ids[0],
        session ->
          order -> {
            final var second = order.getLines().get(1);
            path
              .getValue()
              .with(prober, session)
              .update(
                order,
                new OrderChanges(null, null, List.of(new LineEdit(ids[2], null, 9), new LineEdit(null, "mug", 1)))
              );
            assertSame(second, order.getLines().get(1), path.getKey());
            assertEquals(9, second.getQuantity(), path.getKey());
            return null;
          }
      );
      assertEquals(Arrays.asList((Long) null), prober.seen, path.getKey() + ": the bean's line has no identifier");
    }
  }
}
