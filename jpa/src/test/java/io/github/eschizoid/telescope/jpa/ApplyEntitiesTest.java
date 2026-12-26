package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.apply;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Problem;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Account;
import io.github.eschizoid.telescope.jpa.fixtures.apply.AccountChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.AccountChanges.ProfileChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.AccountMappers;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Catalog;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Crate;
import io.github.eschizoid.telescope.jpa.fixtures.apply.CrateChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Delivery;
import io.github.eschizoid.telescope.jpa.fixtures.apply.DeliveryChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.DeliveryChanges.ItemOrder;
import io.github.eschizoid.telescope.jpa.fixtures.apply.DeliveryItem;
import io.github.eschizoid.telescope.jpa.fixtures.apply.LineEdit;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Order;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderLine;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderMappers;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Profile;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Relay;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Slot;
import io.github.eschizoid.telescope.jpa.fixtures.apply.SlotEdit;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Store;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Ticket;
import io.github.eschizoid.telescope.jpa.fixtures.apply.TicketChanges;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A mapper of {@code apply(...).to(...)} changing managed entities, on both paths: a generated
 * identifier, a version and a back-reference need no {@code protect}, a new line points back at its
 * order, the managed collection keeps its identity, a change to the lines alone moves the order's
 * version, and a customer sent by identifier becomes a reference, each change at the statements it
 * costs.
 */
class ApplyEntitiesTest {

  /** The same mappers, held by a nested class, so they run on the runtime path. */
  static final class Runtime {

    static final Updater<LineEdit, OrderLine> ORDER_LINE = apply(LineEdit.class)
      .to(OrderLine.class)
      .matching(OrderLine::getId)
      .setOnce(OrderLine::getUnitPrice)
      .fromService(Catalog::price);

    static final Updater<LineEdit, OrderLine> PROTECTED_LINE = apply(LineEdit.class)
      .to(OrderLine.class)
      .matching(OrderLine::getId)
      .setOnce(OrderLine::getUnitPrice)
      .fromService(Catalog::price)
      .protect(OrderLine::getOrder);

    static final Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class)
      .to(Order.class)
      .each(Order::getLines, ORDER_LINE)
      .protect(Order::getNumber);

    static final Updater<SlotEdit, Slot> SLOT = apply(SlotEdit.class).to(Slot.class).matching(Slot::getId);

    static final Updater<CrateChanges, Crate> CRATE = apply(CrateChanges.class)
      .to(Crate.class)
      .each(Crate::getSlots, SLOT);

    static final Updater<ProfileChanges, Profile> PROFILE = apply(ProfileChanges.class)
      .to(Profile.class)
      .setOnce(Profile::getSince)
      .to("day one");

    static final Updater<AccountChanges, Account> ACCOUNT = apply(AccountChanges.class)
      .to(Account.class)
      .set(Account::getProfile)
      .from(AccountChanges::profile, PROFILE);

    static final Updater<TicketChanges, Ticket> TICKET = apply(TicketChanges.class).to(Ticket.class);

    static final Updater<AccountChanges, Account> RELAYED = apply(AccountChanges.class)
      .to(Account.class)
      .set(Account::getName)
      .fromService(Relay::name)
      .ignoring(AccountChanges::name)
      .set(Account::getProfile)
      .from(AccountChanges::profile, PROFILE);

    static final Updater<ItemOrder, DeliveryItem> ITEM = apply(ItemOrder.class)
      .to(DeliveryItem.class)
      .matching(DeliveryItem::getId);

    static final Updater<DeliveryChanges, Delivery> DELIVERY = apply(DeliveryChanges.class)
      .to(Delivery.class)
      .each(Delivery::getItems, ITEM);
  }

  private static final Catalog CATALOG = new Catalog();
  private static Store store;

  @BeforeAll
  static void open() {
    store = Store.open("apply-entities");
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
  @DisplayName("the shop's mappers run their generated code, and the nested ones the runtime path")
  void eachPathRunsItsOwn() {
    assertTrue(OrderMappers.ORDER_CHANGES.explain().generated());
    assertFalse(Runtime.ORDER_CHANGES.explain().generated());
  }

  @Test
  @DisplayName(
    "explain() shows a matching on a generated identifier and who sets the back-reference, the same on both paths"
  )
  void explainsTheKeyAndTheBackReference() {
    final var changes = """
      OrderMappers.ORDER_CHANGES changes an Order with an OrderChanges

        FIELD        CHANGED BY
        number       nothing, protected
        address      OrderChanges.address, if sent
        customer     OrderChanges.customer, as a Customer by its id, made by EntityManager with no query; \
      no EntityManager handed over yet
        lines        OrderChanges.lines, each one by ORDER_LINE; lines not sent stay on update

        NOT CHANGED  Order.id, Order.version
        RUNS AS      generated code""";
    final var line = """
      OrderMappers.ORDER_LINE changes an OrderLine with a LineEdit

        FIELD      CHANGED BY
        id         finds the element: LineEdit.id; a LineEdit without one makes a new one
        sku        LineEdit.sku, if sent
        quantity   LineEdit.quantity, if sent
        unitPrice  the Catalog service's price, asked for a new one only; no Catalog handed over yet
        order      the Order holding it, set by Order.lines

        RUNS AS    generated code""";
    assertEquals(changes, OrderMappers.ORDER_CHANGES.explain().toString());
    assertEquals(line, OrderMappers.ORDER_LINE.explain().toString());
    // The runtime path says the same of its own fields, but for how each runs. Inside a native
    // image a chain on the runtime path finds no field holding it, and names itself by its words.
    final var howItRuns = "(?m)^  RUNS AS .*$";
    for (final var pair : List.of(
      List.of(changes, Runtime.ORDER_CHANGES.explain().toString()),
      List.of(line, Runtime.ORDER_LINE.explain().toString())
    )) {
      assertEquals(
        pair.get(0).replaceAll(howItRuns, ""),
        pair
          .get(1)
          .replace("Runtime.", "OrderMappers.")
          .replace("apply(OrderChanges.class).to(Order.class)", "OrderMappers.ORDER_CHANGES")
          .replace("by apply(LineEdit.class).to(OrderLine.class)", "by ORDER_LINE")
          .replace("apply(LineEdit.class).to(OrderLine.class)", "OrderMappers.ORDER_LINE")
          .replaceAll(howItRuns, "")
      );
    }
  }

  @Test
  @DisplayName("an updater protecting the back-reference it needs no word for is still accepted, on both paths")
  void protectedBackReferenceAccepted() {
    for (final var path : Map.of(
      "generated",
      OrderMappers.PROTECTED_LINE,
      "runtime",
      Runtime.PROTECTED_LINE
    ).entrySet()) {
      final var line = new OrderLine();
      final var order = new Order();
      line.setOrder(order);
      path.getValue().with(CATALOG).update(line, new LineEdit(null, "tea", 3));
      assertEquals(3, line.getQuantity(), path.getKey());
      assertSame(order, line.getOrder(), path.getKey());
    }
  }

  @Test
  @DisplayName(
    "lines sent with no ids are added beside the held ones, and a service that clears the held lines first is left" +
      " with the lines sent"
  )
  void linesSentWithoutIdentifiers() {
    final var sent = new OrderChanges(null, null, List.of(new LineEdit(null, "mug", 2), new LineEdit(null, "tea", 1)));
    for (final var path : paths().entrySet()) {
      final var added = store.seed();
      store.withOrder(
        added[0],
        session ->
          order -> {
            path.getValue().with(CATALOG, session).update(order, sent);
            return null;
          }
      );
      assertEquals(
        "[#:mugx1@4.50, #:teax2@3.00, #:teax3@3.00, #:mugx2@4.50, #:teax1@3.00]",
        lines(store.stored(added[0])),
        path.getKey()
      );
      final var cleared = store.seed();
      store.withOrder(
        cleared[0],
        session ->
          order -> {
            if (sent.lines() != null) order.getLines().clear();
            path.getValue().with(CATALOG, session).update(order, sent);
            return null;
          }
      );
      assertEquals("[#:mugx2@4.50, #:teax1@3.00]", lines(store.stored(cleared[0])), path.getKey());
    }
  }

  @Test
  @DisplayName(
    "behind the same guard, a change that sends no lines keeps the three held, and one that sends an empty list" +
      " leaves none, as a PATCH did before"
  )
  void theGuardClearsOnlyWhereLinesAreSent() {
    for (final var path : paths().entrySet()) {
      for (final var sent : List.of(
        new OrderChanges(null, "2 Side St", null),
        new OrderChanges(null, null, List.<LineEdit>of())
      )) {
        final var ids = store.seed();
        store.withOrder(
          ids[0],
          session ->
            order -> {
              if (sent.lines() != null) order.getLines().clear();
              path.getValue().with(CATALOG, session).update(order, sent);
              return null;
            }
        );
        assertEquals(
          sent.lines() == null ? "[#:mugx1@4.50, #:teax2@3.00, #:teax3@3.00]" : "[]",
          lines(store.stored(ids[0])),
          path.getKey() + " " + sent
        );
      }
    }
  }

  @Test
  @DisplayName("updating line 2's quantity writes only it, moves the order's version, and costs two statements")
  void updateOneLine() {
    for (final var path : paths().entrySet()) {
      final var seeded = store.seed();
      store.withOrder(
        seeded[0],
        session ->
          order -> {
            final var lines = order.getLines();
            final var back = path
              .getValue()
              .with(CATALOG, session)
              .update(order, new OrderChanges(null, null, List.of(new LineEdit(seeded[2], null, 9))));
            assertSame(order, back, path.getKey());
            assertSame(lines, order.getLines(), path.getKey() + ": the managed collection keeps its identity");
            return null;
          }
      );
      final var statements = store.statistics().getPrepareStatementCount();
      final var stored = store.stored(seeded[0]);
      assertEquals("[#:mugx1@4.50, #:teax9@3.00, #:teax3@3.00]", lines(stored), path.getKey());
      assertEquals(1L, stored.getVersion(), path.getKey() + ": a change to the lines alone moves the version");
      assertEquals(2L, statements, path.getKey() + ": the line's UPDATE and the order's version");
    }
  }

  @Test
  @DisplayName(
    "a managed set of slots equal by id changes one quantity with the slot's UPDATE and the crate's version alone"
  )
  void setEqualById() {
    for (final var path : Map.of("generated", OrderMappers.CRATE, "runtime", Runtime.CRATE).entrySet()) {
      final var ids = store.seedCrate();
      store.withCrate(
        ids[0],
        session ->
          crate -> {
            final var slots = crate.getSlots();
            path.getValue().update(crate, new CrateChanges(List.of(new SlotEdit(ids[2], 9)), null));
            assertSame(slots, crate.getSlots(), path.getKey() + ": the managed set keeps its identity");
            return null;
          }
      );
      final var statistics = store.statistics();
      final var statements = statistics.getPrepareStatementCount();
      final var inserted = statistics.getEntityInsertCount();
      final var deleted = statistics.getEntityDeleteCount();
      final var stored = store.storedCrate(ids[0]);
      final var quantities = new TreeMap<Long, Integer>();
      for (final var slot : stored.getSlots()) quantities.put(slot.getId(), slot.getQuantity());
      assertEquals(Map.of(ids[1], 1, ids[2], 9, ids[3], 3), quantities, path.getKey());
      assertEquals(1L, stored.getVersion(), path.getKey());
      assertEquals(2L, statements, path.getKey() + ": the slot's UPDATE and the crate's version");
      assertEquals(0L, inserted, path.getKey() + ": no insert");
      assertEquals(0L, deleted, path.getKey() + ": no delete");
    }
  }

  @Test
  @DisplayName(
    "an update of a managed map of labels writes the one label sent, keeps the other, and moves the crate's version"
  )
  void mapMerges() {
    for (final var path : Map.of("generated", OrderMappers.CRATE, "runtime", Runtime.CRATE).entrySet()) {
      final var ids = store.seedCrate();
      store.withCrate(
        ids[0],
        session ->
          crate -> {
            final var labels = crate.getLabels();
            path.getValue().update(crate, new CrateChanges(null, Map.of("dark", "on")));
            assertSame(labels, crate.getLabels(), path.getKey() + ": the managed map keeps its identity");
            return null;
          }
      );
      final var statements = store.statistics().getPrepareStatementCount();
      final var stored = store.storedCrate(ids[0]);
      assertEquals(Map.of("beta", "on", "dark", "on"), stored.getLabels(), path.getKey());
      assertEquals(1L, stored.getVersion(), path.getKey());
      assertEquals(2L, statements, path.getKey() + ": the label's UPDATE and the crate's version");
    }
  }

  @Test
  @DisplayName("a line with no key is added, built whole, pointing back at its order")
  void addedLinePointsBack() {
    for (final var path : paths().entrySet()) {
      final var ids = store.seed();
      store.withOrder(
        ids[0],
        session ->
          order -> {
            path
              .getValue()
              .with(CATALOG, session)
              .update(order, new OrderChanges(null, null, List.of(new LineEdit(null, "mug", 2))));
            assertSame(order, order.getLines().getLast().getOrder(), path.getKey());
            return null;
          }
      );
      final var stored = store.stored(ids[0]);
      assertEquals("[#:mugx1@4.50, #:teax2@3.00, #:teax3@3.00, #:mugx2@4.50]", lines(stored), path.getKey());
      assertEquals(1L, stored.getVersion(), path.getKey());
    }
  }

  @Test
  @DisplayName("a replace removes the held lines not sent, and makes a customer sent by id a reference")
  void replaceRemovesAndRefers() {
    for (final var path : paths().entrySet()) {
      final var seeded = store.seed();
      store.withOrder(
        seeded[0],
        session ->
          order -> {
            path
              .getValue()
              .with(CATALOG, session)
              .replace(order, new OrderChanges(seeded[5], "2 Side St", List.of(new LineEdit(seeded[2], "tea", 2))));
            return null;
          }
      );
      final var statements = store.statistics().getPrepareStatementCount();
      final var stored = store.stored(seeded[0]);
      assertEquals("[#:teax2@3.00]", lines(stored), path.getKey());
      assertEquals("bo", stored.getCustomer().getName(), path.getKey());
      assertEquals("2 Side St", stored.getAddress(), path.getKey());
      assertEquals(4L, statements, path.getKey() + ": four statements");
    }
  }

  @Test
  @DisplayName(
    "a nested entity an updater makes needs no word for its @Id and @Version, is saved with its owner, and changes" +
      " in place after"
  )
  void nestedEntity() {
    assertTrue(AccountMappers.ACCOUNT.explain().generated());
    for (final var path : Map.of("generated", AccountMappers.ACCOUNT, "runtime", Runtime.ACCOUNT).entrySet()) {
      final long id = store.inSession(session -> {
        final var account = new Account();
        account.setName("ada");
        session.persist(account);
        session.flush();
        return account.getId();
      });
      store.inSession(session -> {
        path.getValue().update(session.find(Account.class, id), new AccountChanges(null, new ProfileChanges("hello")));
        return null;
      });
      final var made = store.inSession(session -> {
        final var profile = session.find(Account.class, id).getProfile();
        return (
          profile.getBio() + " " + profile.getSince() + " " + (profile.getId() != null) + " " + profile.getVersion()
        );
      });
      assertEquals("hello day one true 0", made, path.getKey());
      store.inSession(session -> {
        final var account = session.find(Account.class, id);
        final var profile = account.getProfile();
        path.getValue().update(account, new AccountChanges(null, new ProfileChanges("bye")));
        assertSame(profile, account.getProfile(), path.getKey() + ": the held profile is changed in place");
        return null;
      });
      final var changed = store.inSession(session -> {
        final var profile = session.find(Account.class, id).getProfile();
        return profile.getBio() + " " + profile.getSince() + " " + profile.getVersion();
      });
      assertEquals("bye day one 1", changed, path.getKey());
    }
  }

  @Test
  @DisplayName("two ids naming no customer are both refused, found with one query, and nothing is written")
  void missingReferencesTogether() {
    for (final var path : Map.of("generated", AccountMappers.TICKET, "runtime", Runtime.TICKET).entrySet()) {
      final long id = store.inSession(session -> {
        final var ticket = new Ticket();
        ticket.setNote("first");
        session.persist(ticket);
        session.flush();
        return ticket.getId();
      });
      final var refused = store.inSession(session -> {
        final var ticket = session.find(Ticket.class, id);
        store.statistics().clear();
        final var thrown = assertThrows(RefusedValueException.class, () ->
          path.getValue().with(session).update(ticket, new TicketChanges(998L, 999L, "second"))
        );
        assertEquals(1L, store.statistics().getPrepareStatementCount(), path.getKey() + ": one query for both");
        return thrown;
      });
      assertEquals(
        List.of(new Problem("buyer", "no Customer has this id"), new Problem("seller", "no Customer has this id")),
        refused.problems(),
        path.getKey()
      );
      assertEquals("2 values were refused: buyer, seller", refused.getMessage(), path.getKey());
      assertEquals("first", store.inSession(session -> session.find(Ticket.class, id).getNote()), path.getKey());
    }
  }

  @Test
  @DisplayName("a change a bean makes looks its own references up before it writes, inside another change")
  void aBeansChangeChecksItsOwnReferences() {
    for (final var path : Map.of("generated", AccountMappers.RELAYED, "runtime", Runtime.RELAYED).entrySet()) {
      final long[] ids = store.inSession(session -> {
        final var ticket = new Ticket();
        ticket.setNote("first");
        session.persist(ticket);
        final var account = new Account();
        account.setName("ada");
        session.persist(account);
        session.flush();
        return new long[] { ticket.getId(), account.getId() };
      });
      store.inSession(session -> {
        final var account = session.find(Account.class, ids[1]);
        final var refused = assertThrows(RefusedValueException.class, () ->
          path.getValue().with(new Relay(session, ids[0])).update(account, new AccountChanges("bo", null))
        );
        assertEquals("buyer: no Customer has this id", refused.getMessage(), path.getKey());
        assertEquals("first", session.find(Ticket.class, ids[0]).getNote(), path.getKey() + ": the ticket kept");
        assertEquals("ada", account.getName(), path.getKey());
        return null;
      });
    }
  }

  @Test
  @DisplayName("three new items naming three products are one query, and an unknown product on two items names both")
  void productsLookedUpTogether() {
    for (final var path : Map.of("generated", AccountMappers.DELIVERY, "runtime", Runtime.DELIVERY).entrySet()) {
      final var products = store.seedProducts(3);
      final long id = store.inSession(session -> {
        final var delivery = new Delivery();
        delivery.setNote("first");
        session.persist(delivery);
        session.flush();
        return delivery.getId();
      });
      final var statements = store.inSession(session -> {
        final var delivery = session.find(Delivery.class, id);
        delivery.getItems().size();
        store.statistics().clear();
        path
          .getValue()
          .with(session)
          .update(
            delivery,
            new DeliveryChanges(
              null,
              List.of(
                new ItemOrder(null, products[1], 1),
                new ItemOrder(null, products[2], 2),
                new ItemOrder(null, products[3], 3)
              )
            )
          );
        return store.statistics().getPrepareStatementCount();
      });
      assertEquals(1L, statements, path.getKey() + ": one query for the three products");
      final var refused = store.inSession(session -> {
        final var delivery = session.find(Delivery.class, id);
        delivery.getItems().size();
        store.statistics().clear();
        final var thrown = assertThrows(RefusedValueException.class, () ->
          path
            .getValue()
            .with(session)
            .update(
              delivery,
              new DeliveryChanges(
                "second",
                List.of(
                  new ItemOrder(null, 999_999L, 1),
                  new ItemOrder(null, products[1], 2),
                  new ItemOrder(null, 999_999L, 3)
                )
              )
            )
        );
        assertEquals(1L, store.statistics().getPrepareStatementCount(), path.getKey() + ": one query");
        assertEquals("first", delivery.getNote(), path.getKey());
        assertEquals(3, delivery.getItems().size(), path.getKey());
        return thrown;
      });
      assertEquals(
        List.of(
          new Problem("items[0].product", "no Product has this id"),
          new Problem("items[2].product", "no Product has this id")
        ),
        refused.problems(),
        path.getKey()
      );
    }
  }

  @Test
  @DisplayName("the products 3 and 30 new or held items name are looked up in one query, before the flush")
  void referencesCostOneQuery() {
    for (final var path : Map.of("generated", AccountMappers.DELIVERY, "runtime", Runtime.DELIVERY).entrySet()) {
      for (final var count : List.of(3, 30)) {
        final var products = store.seedProducts(2 * count);
        final long id = store.inSession(session -> {
          final var delivery = new Delivery();
          session.persist(delivery);
          session.flush();
          return delivery.getId();
        });
        final var added = new ArrayList<ItemOrder>();
        for (var i = 1; i <= count; i++) added.add(new ItemOrder(null, products[i], i));
        final long made = store.inSession(session -> {
          final var delivery = session.find(Delivery.class, id);
          delivery.getItems().size();
          store.statistics().clear();
          path.getValue().with(session).update(delivery, new DeliveryChanges(null, added));
          return store.statistics().getPrepareStatementCount();
        });
        assertEquals(1L, made, path.getKey() + ", " + count + " new items: one query");
        final long changed = store.inSession(session -> {
          final var delivery = session.find(Delivery.class, id);
          final var moved = new ArrayList<ItemOrder>();
          for (final var item : delivery.getItems()) {
            moved.add(new ItemOrder(item.getId(), products[count + moved.size() + 1], null));
          }
          store.statistics().clear();
          path.getValue().with(session).update(delivery, new DeliveryChanges(null, moved));
          return store.statistics().getPrepareStatementCount();
        });
        assertEquals(1L, changed, path.getKey() + ", " + count + " held items: one query");
      }
    }
  }

  @Test
  @DisplayName("a replace that takes a line out clears the line's order, and keeps the order of each line it keeps")
  void replaceClearsTheBackReference() {
    for (final var path : paths().entrySet()) {
      final var ids = store.seed();
      store.withOrder(
        ids[0],
        session ->
          order -> {
            final var removed = order.getLines().get(0);
            final var kept = order.getLines().get(1);
            path
              .getValue()
              .with(CATALOG, session)
              .replace(order, new OrderChanges(ids[4], "1 Main St", List.of(new LineEdit(ids[2], "tea", 2))));
            assertNull(removed.getOrder(), path.getKey() + ": the line taken out points at no order");
            assertSame(order, kept.getOrder(), path.getKey());
            return null;
          }
      );
      assertEquals("[#:teax2@3.00]", lines(store.stored(ids[0])), path.getKey());
    }
  }

  @Test
  @DisplayName("a customer id naming no customer is refused before anything is written")
  void missingCustomerRefused() {
    for (final var path : paths().entrySet()) {
      final var ids = store.seed();
      final var refused = store.withOrder(
        ids[0],
        session ->
          order ->
            assertThrows(RefusedValueException.class, () ->
              path
                .getValue()
                .with(CATALOG, session)
                .update(order, new OrderChanges(999L, "2 Side St", List.of()))
            )
      );
      assertEquals("customer: no Customer has this id", refused.getMessage(), path.getKey());
      assertEquals("1 Main St", store.stored(ids[0]).getAddress(), path.getKey());
    }
  }
}
