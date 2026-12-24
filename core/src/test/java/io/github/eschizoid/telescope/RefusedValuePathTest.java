package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.Telescope.mapper;
import static io.github.eschizoid.telescope.mapping.Mapping.compute;
import static io.github.eschizoid.telescope.mapping.Mapping.when;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins the path a value a row refuses is named by as it travels out of an edit mapper on the
 * runtime path: the source property holding it, an element's index in a list, a value's key in a
 * map, a nested pair's property, and no position for an element of a set; and that a mapper that is
 * not an edit mapper adds none.
 */
class RefusedValuePathTest {

  public record Sent(String code) {}

  public record Kept(String code, int weight) {}

  public record Box(String label, Sent inside) {}

  public record Crate(String label, Kept inside) {}

  public record Shipment(List<Sent> items, Map<String, Sent> byShelf, Set<Sent> spare, Box box) {}

  public record Stored(List<Kept> items, Map<String, Kept> byShelf, Set<Kept> spare, Crate box) {}

  /** How many items in stock a code starting with {@code S} takes from, one each. */
  static final AtomicInteger STOCK = new AtomicInteger();

  /** How many times the row has run. */
  static final AtomicInteger CALLS = new AtomicInteger();

  /** One refusal, held and thrown again for every code starting with {@code C}. */
  static final RefusedValueException HELD = new RefusedValueException("code", "held");

  static int weigh(final Sent sent) {
    CALLS.incrementAndGet();
    if (sent.code().startsWith("C")) throw HELD;
    if (sent.code().startsWith("S") && STOCK.getAndDecrement() <= 0) {
      throw new RefusedValueException("code", "out of stock");
    }
    if (sent.code().startsWith("X")) throw new RefusedValueException("code", "no item " + sent.code());
    return sent.code().length();
  }

  static final EditMapper<Sent, Kept> ITEM = edits(
    Sent.class,
    Kept.class,
    compute(Kept::weight, RefusedValuePathTest::weigh)
  );

  static final EditMapper<Box, Crate> BOX = edits(Box.class, Crate.class);

  public record Order(List<Sent> items) {}

  public record Placed(List<Gated> items) {}

  public record Gated(String code, int weight) {}

  static boolean stocked(final Sent sent) {
    if (sent.code().startsWith("X")) throw new RefusedValueException("code", "not stocked");
    return true;
  }

  static final EditMapper<Sent, Gated> GATED = edits(
    Sent.class,
    Gated.class,
    when(RefusedValuePathTest::stocked, compute(Gated::weight, RefusedValuePathTest::weigh))
  );

  static final EditMapper<Order, Placed> ORDER = edits(Order.class, Placed.class);

  static final EditMapper<Shipment, Stored> SHIPMENT = edits(Shipment.class, Stored.class);

  static final TwoWayMapper<Sent, Kept> PLAIN = mapper(
    Sent.class,
    Kept.class,
    compute(Kept::weight, RefusedValuePathTest::weigh)
  );

  private static Map<String, Sent> shelves(final String... codes) {
    final var shelves = new LinkedHashMap<String, Sent>();
    for (var i = 0; i < codes.length; i++) shelves.put("s" + i, new Sent(codes[i]));
    return shelves;
  }

  private static String refused(final Shipment shipment) {
    return assertThrows(RefusedValueException.class, () -> SHIPMENT.forward(shipment)).getMessage();
  }

  @Test
  @DisplayName("an element of a list is named by its index, a value of a map by its key, a nested pair by its property")
  void eachLevelAddsWhereTheValueIs() {
    final var fine = new Box("b", new Sent("ok"));
    assertEquals(
      "items[1].code: no item X1",
      refused(new Shipment(List.of(new Sent("a"), new Sent("X1")), shelves(), Set.of(), fine))
    );
    assertEquals("byShelf[s1].code: no item X2", refused(new Shipment(List.of(), shelves("a", "X2"), Set.of(), fine)));
    assertEquals(
      "box.inside.code: no item X3",
      refused(new Shipment(List.of(), shelves(), Set.of(), new Box("b", new Sent("X3"))))
    );
  }

  @Test
  @DisplayName("an element of a set is named by the set alone")
  void aSetGivesNoPosition() {
    final var spare = new LinkedHashSet<>(List.of(new Sent("a"), new Sent("X4")));
    assertEquals(
      "spare.code: no item X4",
      refused(new Shipment(List.of(), shelves(), spare, new Box("b", new Sent("ok"))))
    );
  }

  @Test
  @DisplayName("a mapper that is not an edit mapper adds no level to what the row names")
  void aPlainMapperAddsNone() {
    final var refused = assertThrows(RefusedValueException.class, () -> PLAIN.forward(new Sent("X5")));
    assertEquals("code", refused.getField());
    assertNull(new RefusedValueException("whole").getField());
  }

  @Test
  @DisplayName(
    "a row that refuses the second line once the first took the last item is named at the second, and runs once a line"
  )
  void aStatefulRowIsNamedWhereItRefusedAndRunsOnce() {
    STOCK.set(1);
    CALLS.set(0);
    final var fine = new Box("b", new Sent("ok"));
    assertEquals(
      "items[1].code: out of stock",
      refused(new Shipment(List.of(new Sent("S1"), new Sent("S2")), shelves(), Set.of(), fine))
    );
    assertEquals(2, CALLS.get(), "each line's row runs once, and none again to find the line refused");
  }

  @Test
  @DisplayName("a refusal held and thrown again is not changed by the path a level names it with")
  void aHeldRefusalIsNotChanged() {
    final var fine = new Box("b", new Sent("ok"));
    final var shipment = new Shipment(List.of(new Sent("a"), new Sent("C1")), shelves(), Set.of(), fine);
    final var first = assertThrows(RefusedValueException.class, () -> SHIPMENT.forward(shipment));
    final var second = assertThrows(RefusedValueException.class, () -> SHIPMENT.forward(shipment));
    assertEquals("items[1].code: held", first.getMessage());
    assertEquals("items[1].code: held", second.getMessage());
    assertEquals("code", HELD.getField(), "the held refusal keeps the path it was made with");
    var cause = first.getCause();
    while (cause.getCause() != null) cause = cause.getCause();
    assertEquals(HELD, cause, "the refusal the row threw is the innermost cause");
  }

  @Test
  @DisplayName("a value a when(...) predicate refuses travels as itself, named at the element it gates")
  void aPredicatesRefusalIsNamedWhereItWasSent() {
    final var refused = assertThrows(RefusedValueException.class, () ->
      ORDER.forward(new Order(List.of(new Sent("a"), new Sent("X7"))))
    );
    assertEquals("items[1].code: not stocked", refused.getMessage());
  }
}
