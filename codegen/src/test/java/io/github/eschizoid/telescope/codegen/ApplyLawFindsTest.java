package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Changes the law machine of {@code docs/laws.md} broke, compiled with no processor and with the
 * telescope processor and held to one answer on both paths. The held order counts the calls of its
 * getters, which throw at an armed call, and its list of lines counts what is written into it.
 */
class ApplyLawFindsTest {

  private static ApplyColumns columns;

  @BeforeAll
  static void compile() {
    columns = new ApplyColumns(
      ProcessorHarness.source(
        "laws.Line",
        """
        package laws;

        public class Line {
          private Long id;
          private String sku;

          public Line() {}
          public Line(Long id, String sku) { this.id = id; this.sku = sku; }
          public Long getId() { return id; }
          public void setId(Long id) { this.id = id; }
          public String getSku() { return sku; }
          public void setSku(String sku) { this.sku = sku; }
          @Override public String toString() { return id + ":" + sku; }
        }
        """
      ),
      ProcessorHarness.source(
        "laws.Room",
        """
        package laws;

        public class Room {
          private String name;

          public String getName() { return name; }
          public void setName(String name) { this.name = name; }
          @Override public String toString() { return "Room(" + name + ")"; }
        }
        """
      ),
      ProcessorHarness.source(
        "laws.Lines",
        """
        package laws;

        import java.util.ArrayList;

        /** A list of a class telescope does not write in place, counting the writes made into it. */
        public class Lines extends ArrayList<Line> {
          public int writes;

          @Override public Line set(int index, Line line) { writes++; return super.set(index, line); }
          @Override public boolean add(Line line) { writes++; return super.add(line); }
          @Override public Line remove(int index) { writes++; return super.remove(index); }
          @Override public boolean remove(Object line) { writes++; return super.remove(line); }
          @Override public void clear() { writes++; super.clear(); }
        }
        """
      ),
      ProcessorHarness.source(
        "laws.Order",
        """
        package laws;

        import java.util.List;
        import java.util.Map;

        public class Order {
          public static int calls;
          public static int failAt;

          private String id;
          private Long total;
          private List<Line> lines;
          private Room room;
          private Map<String, Room> rooms;
          private List<String> tags;

          static void call() {
            if (++calls == failAt) throw new IllegalStateException("the getter failed");
          }

          public String getId() { return id; }
          public void setId(String id) { this.id = id; }
          public Long getTotal() { call(); return total; }
          public void setTotal(Long total) { this.total = total; }
          public List<Line> getLines() { call(); return lines; }
          public void setLines(List<Line> lines) { this.lines = lines; }
          public Room getRoom() { call(); return room; }
          public void setRoom(Room room) { this.room = room; }
          public Map<String, Room> getRooms() { call(); return rooms; }
          public void setRooms(Map<String, Room> rooms) { this.rooms = rooms; }
          public List<String> getTags() { call(); return tags; }
          public void setTags(List<String> tags) { this.tags = tags; }
          @Override public String toString() {
            return "total=" + total + " lines=" + lines + " room=" + room + " rooms=" + rooms + " tags=" + tags;
          }
        }
        """
      ),
      ProcessorHarness.source("laws.LineChange", "package laws;\n\npublic record LineChange(Long id, String sku) {}\n"),
      ProcessorHarness.source("laws.RoomChange", "package laws;\n\npublic record RoomChange(String name) {}\n"),
      ProcessorHarness.source(
        "laws.OrderChange",
        """
        package laws;

        import java.util.List;
        import java.util.Map;

        public record OrderChange(
          Long total,
          List<LineChange> lines,
          RoomChange room,
          Map<String, RoomChange> rooms,
          List<String> tags
        ) {}
        """
      ),
      ProcessorHarness.source(
        "laws.Item",
        """
        package laws;

        public class Item {
          private Long id;
          private String sku;
          private Ord owner;

          public Item() {}
          public Item(Long id, String sku) { this.id = id; this.sku = sku; }
          public Long getId() { return id; }
          public void setId(Long id) { this.id = id; }
          public String getSku() { return sku; }
          public void setSku(String sku) { this.sku = sku; }
          Ord owner() { return owner; }
          void own(Ord owner) { this.owner = owner; }
          @Override public String toString() { return id + ":" + sku + (owner == null ? "" : "^"); }
        }
        """
      ),
      ProcessorHarness.source(
        "laws.Ord",
        """
        package laws;

        import java.util.ArrayList;
        import java.util.Collections;
        import java.util.List;

        /** An order handing out a view of its items, with a setter, an adder and a remover. */
        public class Ord {
          public static final List<String> CALLS = new ArrayList<>();
          private List<Item> items = new ArrayList<>();

          public List<Item> getItems() { return Collections.unmodifiableList(items); }
          public void setItems(List<Item> items) { CALLS.add("set"); this.items = new ArrayList<>(items); }
          public void addItem(Item item) { CALLS.add("add"); item.own(this); items.add(item); }
          public void removeItem(Item item) { CALLS.add("remove"); item.own(null); items.remove(item); }
        }
        """
      ),
      ProcessorHarness.source(
        "laws.OrdChange",
        "package laws;\n\nimport java.util.List;\n\npublic record OrdChange(List<LineChange> items) {}\n"
      ),
      ProcessorHarness.source(
        "laws.Mappers",
        """
        package laws;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import io.github.eschizoid.telescope.conversion.Updater;

        public interface Mappers {
          Updater<LineChange, Line> LINE = apply(LineChange.class).to(Line.class).matching(Line::getId);
          Updater<OrderChange, Order> ORDER = apply(OrderChange.class)
            .to(Order.class)
            .each(Order::getLines, LINE)
            .protect(Order::getId);
          Updater<LineChange, Item> ITEM = apply(LineChange.class).to(Item.class).matching(Item::getId);
          Updater<OrdChange, Ord> ORD = apply(OrdChange.class).to(Ord.class).each(Ord::getItems, ITEM);
        }
        """
      ),
      ProcessorHarness.source(
        "laws.Scenarios",
        """
        package laws;

        import java.util.ArrayList;
        import java.util.HashMap;
        import java.util.List;
        import java.util.Map;

        public final class Scenarios {

          private Scenarios() {}

          static Order order() {
            final var order = new Order();
            order.setId("o1");
            order.setTotal(5L);
            final var lines = new Lines();
            lines.add(new Line(1L, "mug"));
            lines.add(new Line(2L, "tea"));
            lines.writes = 0;
            order.setLines(lines);
            order.setTags(new ArrayList<>(List.of("a")));
            order.setRooms(new HashMap<>());
            return order;
          }

          /**
           * The change run with each getter call failing in turn: what each run leaves, which is the
           * order as it was wherever the change was refused.
           */
          static String failingEach(final OrderChange change, final boolean replace) {
            Order.failAt = 0;
            Order.calls = 0;
            final var clean = order();
            Order.calls = 0;
            run(clean, change, replace);
            final var calls = Order.calls;
            final var out = new StringBuilder("calls=" + calls);
            for (var at = 1; at <= calls; at++) {
              final var held = order();
              final var before = held.toString();
              Order.calls = 0;
              Order.failAt = at;
              try {
                run(held, change, replace);
                out.append(" ").append(at).append(":ran");
              } catch (final IllegalStateException e) {
                out.append(" ").append(at).append(held.toString().equals(before) ? ":unchanged" : ":LEFT " + held);
              } finally {
                Order.failAt = 0;
              }
            }
            return out.toString();
          }

          private static void run(final Order held, final OrderChange change, final boolean replace) {
            if (replace) Mappers.ORDER.replace(held, change);
            else Mappers.ORDER.update(held, change);
          }

          public static String updateSendingNoLines() {
            return failingEach(new OrderChange(0L, null, null, null, null), false);
          }

          public static String replaceFailingAnywhere() {
            return failingEach(new OrderChange(0L, List.of(new LineChange(2L, "pot")), null, null, List.of("b")), true);
          }

          public static String replaceInTheOrderSent() {
            final var held = order();
            final var lines = new ArrayList<>(held.getLines());
            held.setLines(lines);
            Mappers.ORDER.replace(held, new OrderChange(1L, List.of(new LineChange(2L, "tea"), new LineChange(1L, "mug")), null, null, null));
            final var inPlace = held.getLines() + " same=" + (held.getLines() == lines);
            final var counted = order();
            Mappers.ORDER.replace(counted, new OrderChange(1L, List.of(new LineChange(2L, "tea"), new LineChange(1L, "mug")), null, null, null));
            return inPlace + " | " + counted.getLines() + " through the setter";
          }

          public static String replaceAlreadyInOrder() {
            final var held = order();
            final var lines = (Lines) held.getLines();
            Mappers.ORDER.replace(held, new OrderChange(1L, List.of(new LineChange(1L, "mug"), new LineChange(2L, "tea")), null, null, null));
            return held.getLines() + " same=" + (held.getLines() == lines) + " writes=" + lines.writes;
          }

          public static String replaceAddingFirst() {
            final var held = order();
            Mappers.ORDER.replace(held, new OrderChange(1L, List.of(new LineChange(null, "hat"), new LineChange(1L, "mug")), null, null, null));
            return held.getLines().toString();
          }

          public static String replaceNoLinesWhereNoneHeld() {
            final var held = order();
            held.setLines(null);
            Mappers.ORDER.replace(held, new OrderChange(1L, List.of(), null, null, null));
            return String.valueOf(held.getLines());
          }

          public static String replaceSendingNullCollections() {
            final var held = order();
            held.setLines(new ArrayList<>(held.getLines()));
            final var lines = held.getLines();
            final var tags = held.getTags();
            Mappers.ORDER.replace(held, new OrderChange(1L, null, null, null, null));
            final var emptied = held + " same=" + (held.getLines() == lines && held.getTags() == tags);
            final var none = order();
            none.setLines(null);
            none.setTags(null);
            none.setRooms(null);
            Mappers.ORDER.replace(none, new OrderChange(1L, null, null, null, null));
            return emptied + " | " + none;
          }

          /** Three items 1, 2 and 3, each pointing at the order. */
          static Ord ord() {
            final var ord = new Ord();
            for (final var id : List.of(1L, 2L, 3L)) ord.addItem(new Item(id, "s" + id));
            Ord.CALLS.clear();
            return ord;
          }

          public static String replaceThroughAnAdderAndARemover() {
            final var reordered = ord();
            Mappers.ORD.replace(reordered, new OrdChange(List.of(new LineChange(3L, "s3"), new LineChange(1L, "s1"), new LineChange(2L, "s2"))));
            final var first = reordered.getItems() + " " + Ord.CALLS;
            final var changed = ord();
            final var two = changed.getItems().get(1);
            Mappers.ORD.replace(changed, new OrdChange(List.of(new LineChange(3L, "s3"), new LineChange(null, "n"), new LineChange(1L, "s1"))));
            return first + " | " + changed.getItems() + " " + Ord.CALLS + " removed=" + two;
          }

          public static String elementsOfNulls() {
            final var held = order();
            Mappers.ORDER.update(held, new OrderChange(null, List.of(new LineChange(null, null)), null, null, null));
            final var updated = held.getLines().toString();
            Mappers.ORDER.replace(held, new OrderChange(1L, List.of(new LineChange(1L, "mug"), new LineChange(null, null)), null, null, null));
            return updated + " | " + held.getLines();
          }

          public static String updateSendingAnObjectOfNulls() {
            final var held = order();
            final Map<String, RoomChange> rooms = new HashMap<>();
            rooms.put("r1", new RoomChange(null));
            Mappers.ORDER.update(held, new OrderChange(null, null, new RoomChange(null), rooms, null));
            final var none = held.toString();
            Mappers.ORDER.update(held, new OrderChange(null, null, new RoomChange("hall"), Map.of("r1", new RoomChange("den")), null));
            return none + " | " + held;
          }
        }
        """
      )
    );
  }

  private static String both(final String scenario) {
    final var runtime = ApplyColumns.run(columns.runtime, "laws.Scenarios", scenario);
    final var generated = ApplyColumns.run(columns.generated, "laws.Scenarios", scenario);
    assertEquals(runtime, generated, scenario + ": the runtime path and the generated code agree");
    return runtime;
  }

  @Test
  @DisplayName("an update sending nothing for a collection an each writes never calls its getter")
  void updateSendingNoLinesCallsNoGetterOfThem() {
    assertEquals("calls=1 1:unchanged", both("updateSendingNoLines"));
  }

  @Test
  @DisplayName(
    "a getter failing at any call leaves the object as it was: every getter is called before the first write"
  )
  void aFailingGetterWritesNothing() {
    final var outcome = both("replaceFailingAnywhere");
    assertEquals(false, outcome.contains("LEFT") || outcome.contains("ran"), outcome);
  }

  @Test
  @DisplayName("a replace puts a list in the order sent, in the list held, writing nothing when it is in order")
  void replaceFollowsTheOrderSent() {
    assertEquals("[2:tea, 1:mug] same=true | [2:tea, 1:mug] through the setter", both("replaceInTheOrderSent"));
    assertEquals("[1:mug, 2:tea] same=true writes=0", both("replaceAlreadyInOrder"));
    assertEquals("[null:hat, 1:mug]", both("replaceAddingFirst"));
  }

  @Test
  @DisplayName(
    "a replace keeps the order of a list an adder and a remover write, never going around them through the setter"
  )
  void replaceThroughAnAdderAndARemover() {
    assertEquals(
      "[1:s1^, 2:s2^, 3:s3^] [] | [1:s1^, 3:s3^, null:n^] [remove, add] removed=2:s2",
      both("replaceThroughAnAdderAndARemover")
    );
  }

  @Test
  @DisplayName("a replace sending an empty collection where none is held leaves an empty one")
  void replaceSendingNoElementLeavesAnEmptyCollection() {
    assertEquals("[]", both("replaceNoLinesWhereNoneHeld"));
  }

  @Test
  @DisplayName("a replace sending a null collection or map empties the one held, keeping it, and leaves a held null")
  void replaceSendingNullEmptiesCollections() {
    assertEquals(
      "total=1 lines=[] room=null rooms={} tags=[] same=true | total=1 lines=null room=null rooms=null tags=null",
      both("replaceSendingNullCollections")
    );
  }

  @Test
  @DisplayName(
    "an element of nulls only with no key is nothing sent on update, and an element built as sent on replace"
  )
  void anElementOfNulls() {
    assertEquals("[1:mug, 2:tea] | [1:mug, null:null]", both("elementsOfNulls"));
  }

  @Test
  @DisplayName(
    "an update sending an object of nulls only builds none, nested or under a new key, and one with a value builds it"
  )
  void anObjectOfNullsIsNothingSent() {
    assertEquals(
      "total=5 lines=[1:mug, 2:tea] room=null rooms={} tags=[a]" +
        " | total=5 lines=[1:mug, 2:tea] room=Room(hall) rooms={r1=Room(den)} tags=[a]",
      both("updateSendingAnObjectOfNulls")
    );
  }
}
