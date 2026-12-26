package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.apply;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Basket;
import io.github.eschizoid.telescope.jpa.fixtures.apply.BasketItem;
import io.github.eschizoid.telescope.jpa.fixtures.apply.BasketLines;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Bin;
import io.github.eschizoid.telescope.jpa.fixtures.apply.BinChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Depot;
import io.github.eschizoid.telescope.jpa.fixtures.apply.ItemChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.ItemLine;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Product;
import io.github.eschizoid.telescope.jpa.fixtures.apply.ProductRef;
import io.github.eschizoid.telescope.jpa.fixtures.apply.ReferenceMappers;
import io.github.eschizoid.telescope.jpa.fixtures.apply.SpareChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Stock;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Store;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.hibernate.Hibernate;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The references a mapper of {@code apply(...).to(...)} makes, on both paths: a value carrying no
 * identifier is refused, an {@code EntityManager} of a unit that does not manage the entity is
 * refused when it is bound, an identifier a generic superclass declares takes the entity's type, an
 * association that cascades a persist is built rather than referred to, an entity the persistence
 * context holds is the reference and costs no query, and a reference refused in an element runs no
 * bean a second time.
 */
class ApplyReferencesTest {

  /** The same updaters, held by a nested class, so they run on the runtime path. */
  static final class Runtime {

    static final Updater<ItemChanges, BasketItem> ITEM = apply(ItemChanges.class).to(BasketItem.class);

    static final Updater<BinChanges, Bin> BIN = apply(BinChanges.class).to(Bin.class);

    static final Updater<SpareChanges, Bin> SPARE = apply(SpareChanges.class).to(Bin.class).ignoring(ProductRef::id);

    static final Updater<ItemLine, BasketItem> ITEM_LINE = apply(ItemLine.class)
      .to(BasketItem.class)
      .matching(BasketItem::getId)
      .set(BasketItem::getQuantity)
      .fromService(Stock::take)
      .ignoring(ItemLine::quantity);

    static final Updater<BasketLines, Basket> BASKET = apply(BasketLines.class)
      .to(Basket.class)
      .each(Basket::getItems, ITEM_LINE);
  }

  private static Store store;

  @BeforeAll
  static void open() {
    store = Store.open("apply-references");
  }

  @AfterAll
  static void close() {
    store.close();
  }

  /**
   * A basket holding one item of product {@code product}; answers the basket's id and the item's.
   */
  private static long[] seedItem(final long product) {
    return store.inSession(session -> {
      final var basket = new Basket();
      final var item = new BasketItem();
      item.setQuantity(1);
      item.setProduct(session.getReference(Product.class, product));
      item.setBasket(basket);
      basket.getItems().add(item);
      session.persist(basket);
      session.flush();
      return new long[] { basket.getId(), item.getId() };
    });
  }

  @Test
  @DisplayName("a product sent as a value carrying no id is refused before anything is written")
  void aValueCarryingNoIdentifierIsRefused() {
    for (final var path : Map.of("generated", ReferenceMappers.ITEM, "runtime", Runtime.ITEM).entrySet()) {
      final var products = store.seedProducts(1);
      final var ids = seedItem(products[1]);
      final var refused = store.inSession(session -> {
        final var item = session.find(BasketItem.class, ids[1]);
        final var held = item.getProduct();
        final var thrown = assertThrows(RefusedValueException.class, () ->
          path.getValue().with(session).update(item, new ItemChanges(new ProductRef(null, "tea"), 5))
        );
        assertEquals(1, item.getQuantity(), path.getKey() + ": nothing is written");
        assertSame(held, item.getProduct(), path.getKey() + ": the product stays");
        return thrown.getMessage();
      });
      assertEquals("product.id: a Product is named by its id, and none was sent", refused, path.getKey());
    }
  }

  @Test
  @DisplayName("an EntityManager whose persistence unit does not manage the product is refused when it is bound")
  void anEntityManagerOfAnotherUnitIsRefused() {
    final var registry = new StandardServiceRegistryBuilder()
      .applySetting("hibernate.connection.url", "jdbc:h2:mem:apply-other-unit;DB_CLOSE_DELAY=-1")
      .build();
    try (
      final var other = new MetadataSources(registry)
        .addAnnotatedClass(Depot.class)
        .buildMetadata()
        .buildSessionFactory();
      final var session = other.openSession()
    ) {
      final var refusal =
        " references Product, which the persistence unit of the EntityManager handed over does not manage. Hand" +
        " over the EntityManager of the unit that manages Product.";
      assertEquals(
        "ReferenceMappers.ITEM" + refusal,
        assertThrows(IllegalArgumentException.class, () -> ReferenceMappers.ITEM.with(session)).getMessage()
      );
      // The runtime path names the updater by its field where it finds one, which a native image's
      // accessors do not, so only what follows the name is held to.
      final var runtime = assertThrows(IllegalArgumentException.class, () -> Runtime.ITEM.with(session));
      assertTrue(runtime.getMessage().endsWith(refusal), runtime::getMessage);
    }
  }

  @Test
  @DisplayName("explain() and services() name the reference and the EntityManager it is made through, bound or not")
  void explainNamesTheReference() {
    final var said = """
      ReferenceMappers.ITEM changes a BasketItem with an ItemChanges

        FIELD        CHANGED BY
        product      ItemChanges.product.id, as a Product by its id, made by EntityManager with no query; \
      no EntityManager handed over yet
        quantity     ItemChanges.quantity, if sent
        basket       the Basket holding it, set by Basket.items

        NOT CHANGED  BasketItem.id
      """;
    // The last line says how each path runs; inside a native image a chain on the runtime path
    // finds no field holding it, and names itself by its words.
    final var howItRuns = "(?m)^  RUNS AS .*$";
    assertTrue(ReferenceMappers.ITEM.explain().generated(), ReferenceMappers.ITEM.explain()::toString);
    assertTrue(
      ReferenceMappers.ITEM.explain().toString().endsWith("\n  RUNS AS      generated code"),
      ReferenceMappers.ITEM.explain()::toString
    );
    for (final var path : Map.of("generated", ReferenceMappers.ITEM, "runtime", Runtime.ITEM).entrySet()) {
      assertEquals(List.of(EntityManager.class), path.getValue().services(), path.getKey());
      final var unbound = path
        .getValue()
        .explain()
        .toString()
        .replace("Runtime.ITEM", "ReferenceMappers.ITEM")
        .replace("apply(ItemChanges.class).to(BasketItem.class)", "ReferenceMappers.ITEM")
        .replaceAll(howItRuns, "");
      assertEquals(said, unbound, path.getKey());
      final var bound = store.inSession(session ->
        path
          .getValue()
          .with(session)
          .explain()
          .toString()
          .replace("Runtime.ITEM", "ReferenceMappers.ITEM")
          .replace("apply(ItemChanges.class).to(BasketItem.class)", "ReferenceMappers.ITEM")
          .replaceAll(howItRuns, "")
      );
      assertEquals(said.replace("; no EntityManager handed over yet", ""), bound, path.getKey());
      final var refused = assertThrows(IllegalStateException.class, () ->
        path.getValue().update(new BasketItem(), new ItemChanges(new ProductRef(1L, null), null))
      );
      assertTrue(
        refused
          .getMessage()
          .contains("was handed no EntityManager, which BasketItem.product, a reference to Product by id"),
        path.getKey() + ": " + refused.getMessage()
      );
    }
  }

  @Test
  @DisplayName("a depot whose identifier a generic superclass declares is referred to by its Long, with no load")
  void anIdentifierOfAGenericSuperclassIsTheEntitys() {
    for (final var path : Map.of("generated", ReferenceMappers.BIN, "runtime", Runtime.BIN).entrySet()) {
      final var ids = store.inSession(session -> {
        final var north = new Depot();
        north.setName("north");
        final var south = new Depot();
        south.setName("south");
        session.persist(north);
        session.persist(south);
        final var bin = new Bin();
        bin.setDepot(north);
        session.persist(bin);
        session.flush();
        return new long[] { south.getId(), bin.getId() };
      });
      final long statements = store.inSession(session -> {
        final var bin = session.find(Bin.class, ids[1]);
        store.statistics().clear();
        path.getValue().with(session).update(bin, new BinChanges(ids[0]));
        assertFalse(Hibernate.isInitialized(bin.getDepot()), path.getKey());
        session.flush();
        assertEquals(0L, store.statistics().getEntityLoadCount(), path.getKey());
        return store.statistics().getPrepareStatementCount();
      });
      assertEquals(2L, statements, path.getKey() + ": one query checks the depot exists, and the UPDATE");
      final long depot = store.inSession(session -> session.find(Bin.class, ids[1]).getDepot().getId());
      assertEquals(ids[0], depot, path.getKey());
    }
  }

  @Test
  @DisplayName("an association Hibernate's own cascade persists is built from what is sent, not referred to")
  void aCascadedAssociationIsBuilt() {
    for (final var path : Map.of("generated", ReferenceMappers.SPARE, "runtime", Runtime.SPARE).entrySet()) {
      assertEquals(List.of(), path.getValue().services(), path.getKey());
      final var bin = path.getValue().update(new Bin(), new SpareChanges(new ProductRef(7L, "tea")));
      assertNull(bin.getSpare().getId(), path.getKey() + ": the identifier is the database's");
      assertEquals("tea", bin.getSpare().getName(), path.getKey());
    }
  }

  @Test
  @DisplayName("a product the persistence context holds is the reference, and costs no query")
  void aLoadedReferenceIsTheHeldInstance() {
    for (final var path : Map.of("generated", ReferenceMappers.ITEM, "runtime", Runtime.ITEM).entrySet()) {
      final var products = store.seedProducts(2);
      final var ids = seedItem(products[1]);
      store.inSession(session -> {
        final var item = session.find(BasketItem.class, ids[1]);
        final var loaded = session.find(Product.class, products[2]);
        store.statistics().clear();
        path.getValue().with(session).update(item, new ItemChanges(new ProductRef(products[2], null), null));
        assertEquals(0L, store.statistics().getPrepareStatementCount(), path.getKey());
        assertSame(loaded, item.getProduct(), path.getKey());
        return null;
      });
    }
  }

  @Test
  @DisplayName("a product of the second new item that does not exist is named by its position, no bean asked again")
  void aMissingReferenceRunsNoBeanAgain() {
    for (final var path : Map.of("generated", ReferenceMappers.BASKET, "runtime", Runtime.BASKET).entrySet()) {
      final var products = store.seedProducts(1);
      final long basket = store.inSession(session -> {
        final var made = new Basket();
        session.persist(made);
        return made.getId();
      });
      final var stock = new Stock();
      stock.left.set(9);
      final var first = new ItemLine(null, products[1], 1);
      final var second = new ItemLine(null, -5L, 2);
      final var refused = store.inSession(session -> {
        final var held = session.find(Basket.class, basket);
        return assertThrows(RefusedValueException.class, () ->
          path.getValue().with(session, stock).update(held, new BasketLines(List.of(first, second)))
        );
      });
      assertEquals("items[1].product: no Product has this id", refused.getMessage(), path.getKey());
      assertEquals(List.of(first, second), stock.asked, path.getKey() + ": each item asked once, in order");
    }
  }

  /** The statements an update adding one new item for each of {@code products} prepares. */
  private static long statementsAdding(final Updater<BasketLines, Basket> updater, final long... products) {
    final long basket = store.inSession(session -> {
      final var made = new Basket();
      session.persist(made);
      return made.getId();
    });
    final var stock = new Stock();
    stock.left.set(products.length);
    return store.inSession(session -> {
      final var held = session.find(Basket.class, basket);
      held.getItems().size();
      final var lines = new ArrayList<ItemLine>();
      for (final var product : products) lines.add(new ItemLine(null, product, 1));
      store.statistics().clear();
      updater.with(session, stock).update(held, new BasketLines(lines));
      return store.statistics().getQueryExecutionCount();
    });
  }

  @Test
  @DisplayName("three new items naming three products check them in the one query one new item costs")
  void referencesAreCheckedTogether() {
    for (final var path : Map.of("generated", ReferenceMappers.BASKET, "runtime", Runtime.BASKET).entrySet()) {
      final var products = store.seedProducts(3);
      assertEquals(
        statementsAdding(path.getValue(), products[1]),
        statementsAdding(path.getValue(), products[1], products[2], products[3]),
        path.getKey() + ": one query for the products of a change, whatever their number"
      );
    }
  }

  /**
   * The queries an update moving each held item of a basket, one for each of {@code from}, to the
   * product of {@code to} at its place prepares, none of those products loaded.
   */
  private static long queriesMoving(final Updater<BasketLines, Basket> updater, final long[] from, final long[] to) {
    final long[] items = new long[from.length];
    final long basket = store.inSession(session -> {
      final var made = new Basket();
      for (final var product : from) {
        final var item = new BasketItem();
        item.setQuantity(1);
        item.setProduct(session.getReference(Product.class, product));
        item.setBasket(made);
        made.getItems().add(item);
      }
      session.persist(made);
      session.flush();
      for (var i = 0; i < items.length; i++) items[i] = made.getItems().get(i).getId();
      return made.getId();
    });
    final var stock = new Stock();
    stock.left.set(from.length);
    return store.inSession(session -> {
      final var held = session.find(Basket.class, basket);
      held.getItems().size();
      final var lines = new ArrayList<ItemLine>();
      for (var i = 0; i < items.length; i++) lines.add(new ItemLine(items[i], to[i], 2));
      store.statistics().clear();
      updater.with(session, stock).update(held, new BasketLines(lines));
      return store.statistics().getQueryExecutionCount();
    });
  }

  @Test
  @DisplayName("three held items moved to three products check them in the one query one held item costs")
  void heldReferencesAreCheckedTogether() {
    for (final var path : Map.of("generated", ReferenceMappers.BASKET, "runtime", Runtime.BASKET).entrySet()) {
      final var p = store.seedProducts(8);
      assertEquals(
        queriesMoving(path.getValue(), new long[] { p[1] }, new long[] { p[2] }),
        queriesMoving(path.getValue(), new long[] { p[3], p[4], p[5] }, new long[] { p[6], p[7], p[8] }),
        path.getKey() + ": one query for the products of a change, whatever their number"
      );
    }
  }

  @Test
  @DisplayName("an updater making a reference needs an EntityManager")
  void servicesNameAnEntityManager() {
    assertEquals(List.of(EntityManager.class), ReferenceMappers.ITEM.services());
    assertEquals(List.of(EntityManager.class), Runtime.ITEM.services());
  }
}
