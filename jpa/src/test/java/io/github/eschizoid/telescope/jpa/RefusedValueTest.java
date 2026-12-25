package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.mapping.Mapping.compute;
import static io.github.eschizoid.telescope.mapping.Mapping.drop;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.jpa.fixtures.Dispatch;
import io.github.eschizoid.telescope.jpa.fixtures.DispatchForm;
import io.github.eschizoid.telescope.jpa.fixtures.DispatchMappers;
import io.github.eschizoid.telescope.jpa.fixtures.Node;
import io.github.eschizoid.telescope.jpa.fixtures.NodeForm;
import io.github.eschizoid.telescope.jpa.fixtures.NodeMappers;
import io.github.eschizoid.telescope.jpa.fixtures.Parcel;
import io.github.eschizoid.telescope.jpa.fixtures.ParcelCounts;
import io.github.eschizoid.telescope.jpa.fixtures.ParcelForm;
import io.github.eschizoid.telescope.jpa.fixtures.Product;
import io.github.eschizoid.telescope.jpa.fixtures.Shop;
import io.github.eschizoid.telescope.jpa.fixtures.Warehouse;
import java.util.List;
import java.util.Map;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins, on both paths and counted through Hibernate's statistics, that an edit names where it sent
 * a value it refuses: a value a row's function refuses with a {@link RefusedValueException}, by the
 * property and the position of the element that sent it, and a reference sent by identifier that
 * names no entity, refused before anything is written. The references an edit makes are checked in
 * one query for each class of entity, whatever their number, and in none where the persistence
 * context holds each loaded.
 */
class RefusedValueTest {

  /** The runtime edit mappers of the same pairs. */
  static final class Runtime {

    static final EditMapper<DispatchForm, Dispatch> PLACE = edits(DispatchForm.class, Dispatch.class);

    static final EditMapper<ParcelForm, Parcel> PARCEL = edits(
      ParcelForm.class,
      Parcel.class,
      compute(Parcel::getCount, ParcelCounts::of),
      drop(ParcelForm::quantity)
    );

    static final EditMapper<NodeForm, Node> TREE = edits(NodeForm.class, Node.class);
  }

  private static final Map<String, EditMapper<DispatchForm, Dispatch>> PATHS = Map.of(
    "generated",
    DispatchMappers.PLACE,
    "runtime",
    Runtime.PLACE
  );

  private static Shop shop;

  @BeforeAll
  static void open() {
    shop = Shop.open("refused-value");
  }

  @AfterAll
  static void close() {
    shop.close();
  }

  /**
   * A warehouse, three products and a dispatch from the warehouse of one parcel of the first, in a
   * session of their own: their identifiers, the dispatch's last.
   */
  private static long[] seed() {
    return shop.inSession(session -> {
      final var north = new Warehouse("north");
      session.persist(north);
      final var tea = new Product("tea");
      final var coffee = new Product("coffee");
      final var sugar = new Product("sugar");
      session.persist(tea);
      session.persist(coffee);
      session.persist(sugar);
      final var dispatch = new Dispatch();
      dispatch.setCode("D-" + System.nanoTime());
      dispatch.setWarehouse(north);
      final var parcel = new Parcel();
      parcel.setProduct(tea);
      parcel.setCount(1);
      parcel.setDispatch(dispatch);
      dispatch.getParcels().add(parcel);
      session.persist(dispatch);
      session.flush();
      return new long[] { north.getId(), tea.getId(), coffee.getId(), sugar.getId(), dispatch.getId() };
    });
  }

  /** What the database holds of dispatch {@code id}: its warehouse and each parcel's product. */
  private static String stored(final long id) {
    return shop.inSession(session -> {
      final var dispatch = session.find(Dispatch.class, id);
      return (
        dispatch.getWarehouse().getId() +
        " " +
        dispatch
          .getParcels()
          .stream()
          .map(p -> p.getProduct().getId() + "x" + p.getCount())
          .toList()
      );
    });
  }

  @Test
  @DisplayName("a row refusing the value of the second parcel names parcels[1].quantity, on both paths")
  void aRowsRefusalIsNamedByWhereItWasSent() {
    for (final var path : PATHS.entrySet()) {
      final var ids = seed();
      final var refused = shop.inSession(session ->
        assertThrows(RefusedValueException.class, () ->
          path
            .getValue()
            .with(session)
            .forward(
              new DispatchForm(
                "D-row",
                ids[0],
                List.of(new ParcelForm(ids[1], 2), new ParcelForm(ids[2], 0), new ParcelForm(ids[3], 1))
              )
            )
        )
      );
      assertEquals("parcels[1].quantity", refused.getField(), path.getKey());
      assertEquals("a parcel holds at least one", refused.getReason(), path.getKey());
      assertEquals("parcels[1].quantity: a parcel holds at least one", refused.getMessage(), path.getKey());
    }
  }

  @Test
  @DisplayName("a warehouse that does not exist is refused naming warehouse, never its id, before anything is written")
  void aMissingReferenceIsRefusedBeforeAnythingIsWritten() {
    for (final var path : PATHS.entrySet()) {
      final var ids = seed();
      final var before = stored(ids[4]);
      final var refused = shop.inSession(session -> {
        final var dispatch = session.find(Dispatch.class, ids[4]);
        dispatch.getParcels().size();
        return assertThrows(RefusedValueException.class, () ->
          path
            .getValue()
            .with(session)
            .patchInto(dispatch, new DispatchForm(null, -1L, List.of(new ParcelForm(ids[2], 3))))
        );
      });
      assertEquals("warehouse", refused.getField(), path.getKey());
      assertEquals("warehouse: no Warehouse has this id", refused.getMessage(), path.getKey());
      assertEquals(before, stored(ids[4]), path.getKey() + ": nothing is written");
    }
  }

  @Test
  @DisplayName("a product of the third parcel that does not exist is refused naming parcels[2].product, never its id")
  void aMissingReferenceInAnElementIsNamedByItsPosition() {
    for (final var path : PATHS.entrySet()) {
      final var ids = seed();
      final var refused = shop.inSession(session ->
        assertThrows(RefusedValueException.class, () ->
          path
            .getValue()
            .with(session)
            .forward(
              new DispatchForm(
                "D-missing",
                ids[0],
                List.of(new ParcelForm(ids[1], 1), new ParcelForm(ids[2], 1), new ParcelForm(-7L, 1))
              )
            )
        )
      );
      assertEquals("parcels[2].product: no Product has this id", refused.getMessage(), path.getKey());
    }
  }

  @Test
  @DisplayName(
    "the references an edit makes cost one query for each class of entity, whatever their number, and nothing is" +
      " loaded"
  )
  void referencesAreCheckedOnceForEachClass() {
    for (final var path : PATHS.entrySet()) {
      final var ids = seed();
      final var counted = shop.inSession(session -> {
        shop.statistics().clear();
        final var dispatch = path
          .getValue()
          .with(session)
          .forward(
            new DispatchForm(
              "D-" + System.nanoTime(),
              ids[0],
              List.of(new ParcelForm(ids[1], 1), new ParcelForm(ids[2], 2), new ParcelForm(ids[3], 3))
            )
          );
        final var checked = shop.statistics().getPrepareStatementCount();
        assertFalse(Hibernate.isInitialized(dispatch.getWarehouse()), path.getKey() + ": the warehouse is not loaded");
        session.persist(dispatch);
        session.flush();
        return new long[] { checked, shop.statistics().getEntityLoadCount(), dispatch.getId() };
      });
      assertEquals(2, counted[0], path.getKey() + ": one query for the warehouse, one for the three products");
      assertEquals(0, counted[1], path.getKey() + ": no warehouse or product is loaded");
      assertEquals(ids[0] + " [" + ids[1] + "x1, " + ids[2] + "x2, " + ids[3] + "x3]", stored(counted[2]));
    }
  }

  @Test
  @DisplayName("a reference to an entity the persistence context holds loaded costs no query")
  void aLoadedReferenceCostsNoQuery() {
    for (final var path : PATHS.entrySet()) {
      final var ids = seed();
      final var checked = shop.inSession(session -> {
        session.find(Warehouse.class, ids[0]);
        session.find(Product.class, ids[2]);
        shop.statistics().clear();
        path.getValue().with(session).forward(new DispatchForm("D-loaded", ids[0], List.of(new ParcelForm(ids[2], 1))));
        return shop.statistics().getPrepareStatementCount();
      });
      assertEquals(0, checked, path.getKey());
    }
  }

  @Test
  @DisplayName(
    "a tree of nodes, a pair converted on a cycle, checks the products its nodes hold in one query, on both paths"
  )
  void aTreeOfNodesIsCheckedOnce() {
    for (final var path : Map.of("generated", NodeMappers.TREE, "runtime", Runtime.TREE).entrySet()) {
      final var ids = seed();
      final var tree = new NodeForm(
        ids[1],
        List.of(new NodeForm(ids[2], List.of()), new NodeForm(ids[3], List.of(new NodeForm(ids[1], List.of()))))
      );
      final var checked = shop.inSession(session -> {
        shop.statistics().clear();
        final var root = path.getValue().with(session).forward(tree);
        final var statements = shop.statistics().getPrepareStatementCount();
        assertEquals(2, root.getChildren().size(), path.getKey());
        return statements;
      });
      assertEquals(1, checked, path.getKey() + ": one query for every product the tree holds");
      final var refused = shop.inSession(session ->
        assertThrows(RefusedValueException.class, () ->
          path
            .getValue()
            .with(session)
            .forward(new NodeForm(ids[1], List.of(new NodeForm(ids[2], List.of(new NodeForm(-9L, List.of()))))))
        )
      );
      assertEquals("children[0].children[0].holds: no Product has this id", refused.getMessage(), path.getKey());
    }
  }

  @Test
  @DisplayName(
    "a missing product is named where it was sent though the row counting parcels has no stock left to count them" +
      " again"
  )
  void aMissingReferenceIsNamedWithoutRunningTheRowsAgain() {
    for (final var path : PATHS.entrySet()) {
      final var ids = seed();
      ParcelCounts.STOCK.set(2);
      try {
        final var refused = shop.inSession(session ->
          assertThrows(RefusedValueException.class, () ->
            path
              .getValue()
              .with(session)
              .forward(new DispatchForm("D-stock", ids[0], List.of(new ParcelForm(ids[1], 1), new ParcelForm(-5L, 1))))
          )
        );
        assertEquals("parcels[1].product: no Product has this id", refused.getMessage(), path.getKey());
        assertEquals(0, ParcelCounts.STOCK.get(), path.getKey() + ": each parcel is counted once");
      } finally {
        ParcelCounts.STOCK.set(-1);
      }
    }
  }
}
