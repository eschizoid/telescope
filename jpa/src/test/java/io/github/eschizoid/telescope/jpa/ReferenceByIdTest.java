package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.jpa.fixtures.Bundle;
import io.github.eschizoid.telescope.jpa.fixtures.BundleForm;
import io.github.eschizoid.telescope.jpa.fixtures.Entry;
import io.github.eschizoid.telescope.jpa.fixtures.EntryChanges;
import io.github.eschizoid.telescope.jpa.fixtures.EntryForm;
import io.github.eschizoid.telescope.jpa.fixtures.EntryMappers;
import io.github.eschizoid.telescope.jpa.fixtures.EntryRenamed;
import io.github.eschizoid.telescope.jpa.fixtures.Ledger;
import io.github.eschizoid.telescope.jpa.fixtures.Product;
import io.github.eschizoid.telescope.jpa.fixtures.ProductRef;
import io.github.eschizoid.telescope.jpa.fixtures.Shop;
import io.github.eschizoid.telescope.jpa.fixtures.Stock;
import io.github.eschizoid.telescope.jpa.fixtures.StockChanges;
import io.github.eschizoid.telescope.jpa.fixtures.StockMappers;
import io.github.eschizoid.telescope.jpa.fixtures.Warehouse;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import org.hibernate.Hibernate;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins that an edit mapper writes a many-to-one its source sends by identifier as a reference to
 * the entity, made through the bound {@link EntityManager}, on both paths: the identifier sent
 * under the association's name, a value carrying it, and the identifier renamed by a row. Each
 * write is counted through Hibernate's statistics: the reference loads nothing, one query checks
 * the entity exists, and a changed reference is one UPDATE of the foreign key.
 */
class ReferenceByIdTest {

  /** The runtime edit mappers of the same pairs. */
  static final class Runtime {

    static final EditMapper<EntryChanges, Entry> CHANGES = edits(EntryChanges.class, Entry.class);

    static final EditMapper<EntryForm, Entry> FORM = edits(EntryForm.class, Entry.class);

    static final EditMapper<StockChanges, Stock> STOCK = edits(StockChanges.class, Stock.class);

    static final EditMapper<BundleForm, Bundle> BUNDLE = edits(BundleForm.class, Bundle.class);

    static final EditMapper<EntryRenamed, Entry> RENAMED = edits(
      EntryRenamed.class,
      Entry.class,
      to(EntryRenamed::productId, Entry::getProduct)
    );
  }

  private static Shop shop;

  @BeforeAll
  static void open() {
    shop = Shop.open("reference-by-id");
  }

  @AfterAll
  static void close() {
    shop.close();
  }

  /** The two ways of sending a product, by name, and the mapper each converts through, per path. */
  private record Shape(String name, EditMapper<Object, Entry> mapper, BiFunction<Long, Integer, Object> sent) {}

  @SuppressWarnings("unchecked")
  private static List<Shape> shapes() {
    final var shapes = new ArrayList<Shape>();
    for (final var path : Map.of("generated", true, "runtime", false).entrySet()) {
      final var generated = path.getValue();
      shapes.add(
        new Shape(
          path.getKey() + " by identifier",
          (EditMapper<Object, Entry>) (Object) (generated ? EntryMappers.CHANGES : Runtime.CHANGES),
          EntryChanges::new
        )
      );
      shapes.add(
        new Shape(
          path.getKey() + " carried",
          (EditMapper<Object, Entry>) (Object) (generated ? EntryMappers.FORM : Runtime.FORM),
          (product, quantity) ->
            new EntryForm(product == null ? null : new ProductRef(product, "renamed"), quantity == null ? 0 : quantity)
        )
      );
      shapes.add(
        new Shape(
          path.getKey() + " renamed by a row",
          (EditMapper<Object, Entry>) (Object) (generated ? EntryMappers.RENAMED : Runtime.RENAMED),
          EntryRenamed::new
        )
      );
    }
    return shapes;
  }

  /** Two products and an entry ordering the first, written in a session of their own. */
  private static long[] seed() {
    return shop.inSession(session -> {
      final var tea = new Product("tea");
      final var coffee = new Product("coffee");
      session.persist(tea);
      session.persist(coffee);
      final var entry = new Entry();
      entry.setQuantity(1);
      entry.setProduct(tea);
      session.persist(entry);
      session.flush();
      return new long[] { tea.getId(), coffee.getId(), entry.getId() };
    });
  }

  /** The identifier of the product entry {@code id} orders, read in a session of its own. */
  private static Long productOf(final long id) {
    return shop.inSession(session -> {
      final var product = session.find(Entry.class, id).getProduct();
      return product == null ? null : product.getId();
    });
  }

  @Test
  @DisplayName(
    "a reference sent on patchInto is written as the managed proxy, checked by one query, with one UPDATE and nothing" +
      " loaded"
  )
  void patchIntoWritesTheForeignKeyAlone() {
    for (final var shape : shapes()) {
      final var ids = seed();
      final var written = shop.inSession(session -> {
        final var entry = session.find(Entry.class, ids[2]);
        shop.statistics().clear();
        shape.mapper().with(session).patchInto(entry, shape.sent().apply(ids[1], null));
        assertFalse(Hibernate.isInitialized(entry.getProduct()), shape.name() + ": the reference is not loaded");
        session.flush();
        return new long[] {
          shop.statistics().getPrepareStatementCount(),
          shop.statistics().getEntityUpdateCount(),
          shop.statistics().getEntityLoadCount(),
        };
      });
      final var name = shape.name();
      assertEquals(2, written[0], name + ": one query checks the product exists, and the other is the UPDATE");
      assertEquals(1, written[1], name + ": the entry is updated");
      assertEquals(0, written[2], name + ": no product is loaded");
      assertEquals(ids[1], productOf(ids[2]), name + ": the foreign key names the product sent");
      final var unchanged = shop.inSession(session -> session.find(Product.class, ids[1]).getName());
      assertEquals("coffee", unchanged, name + ": nothing the client sent beside the identifier is written");
    }
  }

  @Test
  @DisplayName("a new entity built by forward refers to the product sent, with no SELECT before its INSERT")
  void forwardBuildsAnEntityReferringToTheProduct() {
    for (final var shape : shapes()) {
      final var ids = seed();
      final var created = shop.inSession(session -> {
        shop.statistics().clear();
        final var entry = shape.mapper().with(session).forward(shape.sent().apply(ids[0], 3));
        session.persist(entry);
        session.flush();
        assertEquals(0, shop.statistics().getEntityLoadCount(), shape.name() + ": no product is loaded");
        assertEquals(1, shop.statistics().getEntityInsertCount(), shape.name());
        return entry.getId();
      });
      assertEquals(ids[0], productOf(created), shape.name());
    }
  }

  @Test
  @DisplayName("a null reference clears the association on into and leaves it on patchInto")
  void nullClearsOnIntoAndIsNotSentOnPatchInto() {
    for (final var shape : shapes()) {
      final var ids = seed();
      shop.inSession(session -> {
        shape.mapper().with(session).patchInto(session.find(Entry.class, ids[2]), shape.sent().apply(null, 4));
        return null;
      });
      assertEquals(ids[0], productOf(ids[2]), shape.name() + ": patchInto leaves what is not sent");
      shop.inSession(session -> {
        shape.mapper().with(session).into(session.find(Entry.class, ids[2]), shape.sent().apply(null, 4));
        return null;
      });
      assertNull(productOf(ids[2]), shape.name() + ": into writes the null");
    }
  }

  @Test
  @DisplayName("a value carrying no identifier is refused before anything is written, on both paths")
  void aValueCarryingNoIdentifierIsRefused() {
    for (final var mapper : List.of(EntryMappers.FORM, Runtime.FORM)) {
      final var ids = seed();
      final var refused = shop.inSession(session -> {
        final var entry = session.find(Entry.class, ids[2]);
        final var thrown = assertThrows(IllegalArgumentException.class, () ->
          mapper.with(session).patchInto(entry, new EntryForm(new ProductRef(null, "tea"), 5))
        );
        assertEquals(1, entry.getQuantity());
        return thrown.getMessage();
      });
      assertEquals(
        "Entry.product was sent a ProductRef with no id, and a reference names a Product that exists. Send its id," +
          " or leave the property out.",
        refused
      );
    }
  }

  @Test
  @DisplayName("an unbound mapper names the reference and the EntityManager it needs, on both paths")
  void unboundIsRefusedNamingTheReference() {
    final var refusals = new LinkedHashMap<String, String>();
    refusals.put("EntryMappers.CHANGES", refusal(EntryMappers.CHANGES));
    refusals.put("Runtime.CHANGES", refusal(Runtime.CHANGES));
    for (final var entry : refusals.entrySet()) {
      assertEquals(
        entry.getKey() +
          " needs a bound EntityManager for Entry.product, a reference to Product by id, and none is bound. Inject the" +
          " EditMapper<EntryChanges, Entry> bean, or bind one with " +
          entry.getKey() +
          ".with(entityManager).",
        entry.getValue()
      );
    }
  }

  private static String refusal(final EditMapper<EntryChanges, Entry> mapper) {
    final var entry = new Entry();
    final var thrown = assertThrows(IllegalStateException.class, () ->
      mapper.patchInto(entry, new EntryChanges(1L, 2))
    );
    assertEquals(0, entry.getQuantity(), "nothing is written");
    return thrown.getMessage();
  }

  @Test
  @DisplayName("each mapper lists the EntityManager as its service and explains the reference, bound or not")
  void servicesAndExplain() {
    for (final var shape : shapes()) {
      assertEquals(List.of(EntityManager.class), shape.mapper().services(), shape.name());
      final var line = shape.name().endsWith("carried")
        ? "Entry.product: reference to Product by id, from ProductRef, whose other properties are not read"
        : "Entry.product: reference to Product by id";
      final var unbound = shape.mapper().explain().toString();
      assertTrue(unbound.contains(line + ", no EntityManager bound"), shape.name() + ": " + unbound);
      final var bound = shop.inSession(session -> shape.mapper().with(session).explain().toString());
      assertTrue(bound.contains(line + ", EntityManager bound"), shape.name() + ": " + bound);
    }
  }

  @Test
  @DisplayName("an EntityManager whose persistence unit does not manage the product is refused when it is bound")
  void anEntityManagerOfAnotherUnitIsRefused() {
    final var registry = new StandardServiceRegistryBuilder()
      .applySetting("hibernate.connection.url", "jdbc:h2:mem:reference-other-unit;DB_CLOSE_DELAY=-1")
      .build();
    try (
      final var other = new MetadataSources(registry)
        .addAnnotatedClass(Ledger.class)
        .buildMetadata()
        .buildSessionFactory();
      final var session = other.openSession()
    ) {
      for (final var path : Map.of(
        "EntryMappers.CHANGES",
        EntryMappers.CHANGES,
        "Runtime.CHANGES",
        Runtime.CHANGES
      ).entrySet()) {
        assertEquals(
          path.getKey() +
            " references Product, which the bound EntityManager's persistence unit does not manage. Bind the" +
            " EntityManager of the unit that manages Product.",
          assertThrows(IllegalArgumentException.class, () -> path.getValue().with(session)).getMessage()
        );
      }
    }
  }

  @Test
  @DisplayName("a warehouse whose identifier a generic superclass declares is referred to by its Long, on both paths")
  void anIdentifierOfAGenericSuperclassIsTheEntitys() {
    for (final var path : Map.of("generated", StockMappers.STOCK, "runtime", Runtime.STOCK).entrySet()) {
      final var ids = shop.inSession(session -> {
        final var north = new Warehouse("north");
        final var south = new Warehouse("south");
        session.persist(north);
        session.persist(south);
        final var stock = new Stock();
        stock.setCount(1);
        stock.setWarehouse(north);
        session.persist(stock);
        session.flush();
        return new long[] { south.getId(), stock.getId() };
      });
      final var statements = shop.inSession(session -> {
        final var stock = session.find(Stock.class, ids[1]);
        shop.statistics().clear();
        path.getValue().with(session).patchInto(stock, new StockChanges(ids[0], null));
        assertFalse(Hibernate.isInitialized(stock.getWarehouse()), path.getKey());
        session.flush();
        assertEquals(0, shop.statistics().getEntityLoadCount(), path.getKey());
        return shop.statistics().getPrepareStatementCount();
      });
      assertEquals(
        2,
        statements,
        path.getKey() + ": one query checks the warehouse exists, and the other is the UPDATE"
      );
      final var warehouse = shop.inSession(session -> session.find(Stock.class, ids[1]).getWarehouse().getId());
      assertEquals(ids[0], warehouse, path.getKey());
    }
  }

  @Test
  @DisplayName("an association Hibernate's own @Cascade persists builds what it is sent, on both paths")
  void aHibernateCascadeBuildsWhatItIsSent() {
    for (final var path : Map.of("generated", StockMappers.BUNDLE, "runtime", Runtime.BUNDLE).entrySet()) {
      assertEquals(List.of(), path.getValue().services(), path.getKey());
      final var bundle = path.getValue().forward(new BundleForm(new ProductRef(7L, "tea")));
      assertNull(bundle.getProduct().getId(), path.getKey());
      assertEquals("tea", bundle.getProduct().getName(), path.getKey());
    }
  }
}
