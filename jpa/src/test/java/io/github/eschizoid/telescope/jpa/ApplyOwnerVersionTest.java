package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.apply;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Catalog;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Drum;
import io.github.eschizoid.telescope.jpa.fixtures.apply.DrumChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.DrumMappers;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Hoop;
import io.github.eschizoid.telescope.jpa.fixtures.apply.HoopEdit;
import io.github.eschizoid.telescope.jpa.fixtures.apply.LineEdit;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Order;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderLine;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderMappers;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Peg;
import io.github.eschizoid.telescope.jpa.fixtures.apply.PegEdit;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Rack;
import io.github.eschizoid.telescope.jpa.fixtures.apply.RackChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Store;
import java.util.List;
import java.util.Map;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The owner's version a change to a {@code mappedBy} collection moves, on both paths: once, through
 * the entity a lazy reference stands for; never for a detached owner, whose session is gone; never
 * twice where the provider's own optimistic locking includes the collection; and not at all, with
 * no statement, for an element sent as it is held.
 */
class ApplyOwnerVersionTest {

  /** The same updaters, held by a nested class, so they run on the runtime path. */
  static final class Runtime {

    static final Updater<LineEdit, OrderLine> ORDER_LINE = apply(LineEdit.class)
      .to(OrderLine.class)
      .matching(OrderLine::getId)
      .setOnce(OrderLine::getUnitPrice)
      .fromService(Catalog::price);

    static final Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class)
      .to(Order.class)
      .each(Order::getLines, ORDER_LINE)
      .protect(Order::getNumber);

    static final Updater<HoopEdit, Hoop> HOOP = apply(HoopEdit.class).to(Hoop.class).matching(Hoop::getId);

    static final Updater<PegEdit, Peg> PEG = apply(PegEdit.class).to(Peg.class).matching(Peg::getId);

    static final Updater<RackChanges, Rack> RACK = apply(RackChanges.class).to(Rack.class).each(Rack::getPegs, PEG);

    static final Updater<DrumChanges, Drum> DRUM = apply(DrumChanges.class).to(Drum.class).each(Drum::getHoops, HOOP);
  }

  private static final Catalog CATALOG = new Catalog();
  private static Store store;

  @BeforeAll
  static void open() {
    store = Store.open("apply-owner-version");
  }

  @AfterAll
  static void close() {
    store.close();
  }

  private static Map<String, Updater<OrderChanges, Order>> paths() {
    return Map.of("generated", OrderMappers.ORDER_CHANGES, "runtime", Runtime.ORDER_CHANGES);
  }

  private static String lines(final Order order) {
    return order.getLines().toString().replaceAll("\\d+:", "#:");
  }

  @Test
  @DisplayName(
    "an order held as a lazy reference is written through it, and the order it stands for moves its version once"
  )
  void anOwnerHeldAsAReference() {
    for (final var path : paths().entrySet()) {
      final var ids = store.seed();
      store.inSession(session -> {
        final var reference = session.getReference(Order.class, ids[0]);
        assertFalse(Hibernate.isInitialized(reference), path.getKey());
        path
          .getValue()
          .with(CATALOG, session)
          .update(reference, new OrderChanges(null, null, List.of(new LineEdit(null, "mug", 2))));
        return null;
      });
      final var stored = store.stored(ids[0]);
      assertEquals("[#:mugx1@4.50, #:teax2@3.00, #:teax3@3.00, #:mugx2@4.50]", lines(stored), path.getKey());
      assertEquals(1L, stored.getVersion(), path.getKey());
    }
  }

  @Test
  @DisplayName("a change to a detached order's lines is written in memory, and no version moves")
  void aDetachedOwnerIsNotIncremented() {
    for (final var path : paths().entrySet()) {
      final var ids = store.seed();
      final var detached = store.stored(ids[0]);
      store.inSession(session ->
        path
          .getValue()
          .with(CATALOG, session)
          .update(detached, new OrderChanges(null, null, List.of(new LineEdit(ids[2], null, 9))))
      );
      assertEquals("[#:mugx1@4.50, #:teax9@3.00, #:teax3@3.00]", lines(detached), path.getKey());
      assertEquals(0L, detached.getVersion(), path.getKey());
      assertEquals(0L, store.stored(ids[0]).getVersion(), path.getKey());
    }
  }

  @Test
  @DisplayName(
    "a collection the provider's optimistic locking includes moves the owner's version once, by the provider"
  )
  void aCollectionTheProviderLocksIsTheProvidersAlone() {
    for (final var path : Map.of("generated", DrumMappers.DRUM, "runtime", Runtime.DRUM).entrySet()) {
      final long id = store.inSession(session -> {
        final var drum = new Drum();
        drum.setLabel("snare");
        session.persist(drum);
        return drum.getId();
      });
      store.inSession(session ->
        path.getValue().update(session.find(Drum.class, id), new DrumChanges(null, List.of(new HoopEdit(null, "10"))))
      );
      store.inSession(session ->
        path.getValue().update(session.find(Drum.class, id), new DrumChanges("bass", List.of(new HoopEdit(null, "12"))))
      );
      final long version = store.inSession(session -> session.find(Drum.class, id).getVersion());
      assertEquals(2L, version, path.getKey() + ": one increment for each change");
    }
  }

  @Test
  @DisplayName("a replace that only reorders pegs whose order an @OrderColumn stores moves the rack's version")
  void aStoredOrderChangedMovesTheVersion() {
    for (final var path : Map.of("generated", DrumMappers.RACK, "runtime", Runtime.RACK).entrySet()) {
      final long[] ids = store.inSession(session -> {
        final var rack = new Rack();
        for (final var label : List.of("a", "b")) {
          final var peg = new Peg();
          peg.setLabel(label);
          peg.setRack(rack);
          rack.getPegs().add(peg);
        }
        session.persist(rack);
        session.flush();
        return new long[] { rack.getId(), rack.getPegs().get(0).getId(), rack.getPegs().get(1).getId() };
      });
      store.inSession(session ->
        path
          .getValue()
          .replace(
            session.find(Rack.class, ids[0]),
            new RackChanges(List.of(new PegEdit(ids[2], "b"), new PegEdit(ids[1], "a")))
          )
      );
      final var stored = store.inSession(session -> {
        final var rack = session.find(Rack.class, ids[0]);
        return rack.getVersion() + " " + rack.getPegs().stream().map(Peg::getLabel).toList();
      });
      assertEquals("1 [b, a]", stored, path.getKey());
    }
  }

  @Test
  @DisplayName("a line sent as it is held leaves the order's version, and issues no statement")
  void anUnchangedLineLeavesTheVersion() {
    for (final var path : paths().entrySet()) {
      final var ids = store.seed();
      store.withOrder(
        ids[0],
        session ->
          order ->
            path
              .getValue()
              .with(CATALOG, session)
              .update(order, new OrderChanges(null, "1 Main St", List.of(new LineEdit(ids[2], "tea", 2))))
      );
      assertEquals(0L, store.statistics().getPrepareStatementCount(), path.getKey());
      assertEquals(0L, store.stored(ids[0]).getVersion(), path.getKey());
    }
  }
}
