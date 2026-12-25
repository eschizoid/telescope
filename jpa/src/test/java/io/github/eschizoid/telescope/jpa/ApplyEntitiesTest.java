package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.mapping.Mapping.keep;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Problem;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Account;
import io.github.eschizoid.telescope.jpa.fixtures.apply.AccountChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.AccountChanges.ProfileChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.AccountMappers;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Catalog;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Crate;
import io.github.eschizoid.telescope.jpa.fixtures.apply.CrateChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.LineEdit;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Order;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderLine;
import io.github.eschizoid.telescope.jpa.fixtures.apply.OrderMappers;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Profile;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Slot;
import io.github.eschizoid.telescope.jpa.fixtures.apply.SlotEdit;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Store;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Ticket;
import io.github.eschizoid.telescope.jpa.fixtures.apply.TicketChanges;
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
 * version, a customer sent by identifier becomes a reference, and no change issues a statement more
 * than the mapper of {@code edits(...)} writing the same change.
 */
class ApplyEntitiesTest {

  /** The same mappers, held by a nested class, so they run on the runtime path. */
  static final class Runtime {

    static final Updater<LineEdit, OrderLine> ORDER_LINE = apply(LineEdit.class)
      .to(OrderLine.class)
      .matching(OrderLine::getId)
      .setOnce(OrderLine::getUnitPrice)
      .using(Catalog::price);

    static final Updater<LineEdit, OrderLine> PROTECTED_LINE = apply(LineEdit.class)
      .to(OrderLine.class)
      .matching(OrderLine::getId)
      .setOnce(OrderLine::getUnitPrice)
      .using(Catalog::price)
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
  }

  /**
   * The mappers of {@code edits(...)} for the same pairs, whose statements the changes are held to.
   */
  static final class Edits {

    static final EditMapper<LineEdit, OrderLine> LINE = edits(
      LineEdit.class,
      OrderLine.class,
      keep(OrderLine::getUnitPrice)
    );

    static final EditMapper<OrderChanges, Order> ORDER = edits(OrderChanges.class, Order.class, keep(Order::getNumber));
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
    assertEquals(OpticNode.Runs.GENERATED, OrderMappers.ORDER_CHANGES.explain().declared().orElseThrow().runs());
    assertEquals(OpticNode.Runs.RUNTIME, Runtime.ORDER_CHANGES.explain().declared().orElseThrow().runs());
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
  @DisplayName("updating line 2's quantity writes only it, moves the order's version, and costs what edits costs")
  void updateOneLine() {
    final var ids = store.seed();
    store.withOrder(
      ids[0],
      session ->
        order -> {
          Edits.ORDER.with(session).into(
            order,
            new OrderChanges(
              ids[4],
              "1 Main St",
              List.of(new LineEdit(ids[1], "mug", 1), new LineEdit(ids[2], "tea", 9), new LineEdit(ids[3], "tea", 3))
            )
          );
          return null;
        }
    );
    final var edits = store.statistics().getPrepareStatementCount();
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
      assertEquals(edits, statements, path.getKey() + ": no statement more than edits");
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
  @DisplayName("a replace removes the held lines not sent, and makes a customer sent by id a reference, as edits costs")
  void replaceRemovesAndRefers() {
    final var ids = store.seed();
    final var full = new OrderChanges(ids[5], "2 Side St", List.of(new LineEdit(ids[2], "tea", 2)));
    store.withOrder(
      ids[0],
      session ->
        order -> {
          Edits.ORDER.with(session).into(order, full);
          return null;
        }
    );
    final var edits = store.statistics().getPrepareStatementCount();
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
      assertEquals(edits, statements, path.getKey() + ": no statement more than edits");
      assertEquals(4L, statements, path.getKey() + ": four statements, as edits issues");
    }
  }

  @Test
  @DisplayName(
    "a nested entity an updater makes needs no word for its @Id and @Version, is saved with its owner, and changes" +
      " in place after"
  )
  void nestedEntity() {
    assertEquals(OpticNode.Runs.GENERATED, AccountMappers.ACCOUNT.explain().declared().orElseThrow().runs());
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
        List.of(new Problem("buyer", "no Customer with id 998"), new Problem("seller", "no Customer with id 999")),
        refused.problems(),
        path.getKey()
      );
      assertEquals("2 values were refused", refused.getMessage(), path.getKey());
      assertEquals("first", store.inSession(session -> session.find(Ticket.class, id).getNote()), path.getKey());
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
              path.getValue().with(CATALOG, session).update(order, new OrderChanges(999L, "2 Side St", List.of()))
            )
      );
      assertEquals("customer: no Customer with id 999", refused.getMessage(), path.getKey());
      assertEquals("1 Main St", store.stored(ids[0]).getAddress(), path.getKey());
    }
  }
}
