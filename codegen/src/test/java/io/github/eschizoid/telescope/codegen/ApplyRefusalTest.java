package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a mapper of {@code apply(...).to(...)} refuses as it is declared, on both paths in one
 * message: the runtime path's the first time the mapper is used, compiled with no processor, and
 * the processor's at compile time.
 */
class ApplyRefusalTest {

  private static final String ORDER = """
    public class Order {
      private String note;
      private String giftNote;
      private String total;
      private Long id;
      public String getNote() { return note; }
      public void setNote(String v) { note = v; }
      public String getGiftNote() { return giftNote; }
      public void setGiftNote(String v) { giftNote = v; }
      public String getTotal() { return total; }
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
    }
    """;

  /**
   * The refusal of {@code mapper}, the initializer of field {@code M}, over the classes {@code
   * models} declares, the same on both paths; or, where both accept it, the services it needs.
   */
  private static String refused(final String mapper, final String... models) {
    final var sources = new ArrayList<JavaFileObject>();
    final var names = List.of("Order", "OrderChanges", "Point", "PointChanges");
    for (final var model : models) {
      final var name = names
        .stream()
        .filter(n -> model.contains("class " + n + " ") || model.contains("record " + n + "("))
        .findFirst()
        .orElseThrow();
      sources.add(ProcessorHarness.source("bad." + name, "package bad;\n" + model));
    }
    sources.add(
      ProcessorHarness.source(
        "bad.Mappers",
        """
          package bad;

          import static io.github.eschizoid.telescope.Telescope.apply;

          import io.github.eschizoid.telescope.conversion.Updater;

          public interface Mappers {
          """ +
          "  " +
          mapper +
          "\n}\n"
      )
    );
    sources.add(
      ProcessorHarness.source(
        "bad.Use",
        """
        package bad;

        public final class Use {
          public static String run() {
            try {
              return Mappers.M.services().toString();
            } catch (RuntimeException e) {
              return e.getMessage();
            }
          }
        }
        """
      )
    );
    final var array = sources.toArray(JavaFileObject[]::new);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), array);
    assertTrue(plain.success(), plain::errorMessages);
    final var atRuntime = ApplyColumns.run(ApplyColumns.loader(plain), "bad.Use", "run");
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), array);
    final var errors = new ArrayList<String>();
    // javac indents each line of a message after the first by two spaces.
    for (final var error : processed.errors()) errors.add(error.getMessage(Locale.ROOT).replace("\n  ", "\n"));
    // A mapper the runtime path accepts answers what it needs, and the processor refuses nothing.
    // The runtime path throws every refusal joined; the processor reports each on its own.
    final var accepted = atRuntime.startsWith("[");
    assertEquals(
      accepted ? List.of() : List.of(atRuntime),
      errors.isEmpty() ? List.of() : List.of(String.join("\n\n", errors)),
      "the processor refuses in the runtime path's words"
    );
    return atRuntime;
  }

  @Test
  @DisplayName("a held property nothing sent names is left as it is, and a property sent and not read is refused")
  void strictOnWhatIsSent() {
    assertEquals(
      """
      Mappers.M cannot use OrderChanges.version: Order has no version

        WRITE  Long version
               in Order, with its setter
        OR     .ignoring(OrderChanges::version)
               read in your service
        OR     take version out of OrderChanges""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).protect(Order::getId);",
        ORDER,
        "public record OrderChanges(String note, Long version) {}"
      )
    );
  }

  @Test
  @DisplayName("a property a change writes whose class has no setter is refused, saying what to do")
  void noSetterRefused() {
    assertEquals(
      """
      Mappers.M cannot write total: Order has no setTotal

        WRITE  .ignoring(OrderChanges::total)
               leaves Order.total alone
        OR     public void setTotal(String total)
               in Order
        OR     take total out of OrderChanges""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class)" +
          ".protect(Order::getId, Order::getGiftNote);",
        ORDER,
        "public record OrderChanges(String note, String total) {}"
      )
    );
  }

  @Test
  @DisplayName("a record to change is refused, saying to build a new one with map")
  void recordRefused() {
    assertEquals(
      """
      Mappers.M cannot change a Point: it is a record

        WRITE  …
               a class with a setter for each property it changes, in place of Point
        OR     map(PointChanges.class).to(Point.class)
               a new one""",
      refused(
        "Updater<PointChanges, Point> M = apply(PointChanges.class).to(Point.class);",
        "public record Point(int x) {}",
        "public record PointChanges(Integer x) {}"
      )
    );
  }

  @Test
  @DisplayName("a property both written and protected is refused")
  void writtenAndProtectedRefused() {
    assertEquals(
      """
      Mappers.M cannot both set and protect note

        WRITE  take .protect(Order::getNote) out
               a change may then write the note
        OR     take .set(Order::getNote).to(…) out
               no change writes it""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).set(Order::getNote)" +
          ".to(\"x\").protect(Order::getNote, Order::getId, Order::getGiftNote);",
        ORDER,
        "public record OrderChanges() {}"
      )
    );
  }

  @Test
  @DisplayName("a property set from what is sent under its name and protected is one refusal, not two")
  void writtenProtectedAndSentRefusedOnce() {
    assertEquals(
      """
      Mappers.M cannot both set and protect note

        WRITE  take .protect(Order::getNote) out
               a change may then write the note
        OR     take .set(Order::getNote).from(OrderChanges::note, …) out
               no change writes it""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).set(Order::getNote)" +
          ".from(OrderChanges::note, String::trim).protect(Order::getNote, Order::getId, Order::getGiftNote);",
        ORDER,
        "public record OrderChanges(String note) {}"
      )
    );
  }

  @Test
  @DisplayName(
    "a matching whose key is not sent, on an updater whose new objects would miss several properties, is one refusal"
  )
  void matchingNothingSendsIsOneRefusal() {
    final var order = """
      public class Order {
        private Long id;
        private String note;
        private String giftNote;
        private String total;
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public String getNote() { return note; }
        public void setNote(String v) { note = v; }
        public String getGiftNote() { return giftNote; }
        public void setGiftNote(String v) { giftNote = v; }
        public String getTotal() { return total; }
        public void setTotal(String v) { total = v; }
      }
      """;
    assertEquals(
      """
      Mappers.M cannot make a new Order: nothing sets its giftNote or total

        WRITE  take .matching(Order::getId) out
               the updater then only changes an Order you hold
        OR     .protect(Order::getGiftNote, Order::getTotal)
               leaves each as new Order() makes it
        OR     .setOnce(Order::…).fromService(…)
               for each one a new Order needs""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).matching(Order::getId);",
        order,
        "public record OrderChanges(String note) {}"
      )
    );
    assertEquals(
      "[]",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class);",
        order,
        "public record OrderChanges(String note) {}"
      )
    );
    assertEquals(
      "[]",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).matching(Order::getId)" +
          ".protect(Order::getGiftNote, Order::getTotal);",
        order,
        "public record OrderChanges(Long id, String note) {}"
      )
    );
  }

  @Test
  @DisplayName("a held key and a sent key that can never be equal are refused as the mapper is declared")
  void keysNeverEqualRefused() {
    assertEquals(
      """
      Mappers.M cannot match by Order::getId: it compares a Long with OrderChanges.id, a Boolean

        WRITE  .matching(Order::getId).from(…)
               a sent key of one type with it""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).matching(Order::getId)" +
          ".protect(Order::getNote, Order::getGiftNote);",
        ORDER,
        "public record OrderChanges(Boolean id) {}"
      )
    );
  }

  @Test
  @DisplayName("a setOnce in an updater with no matching is no refusal: another updater may name it")
  void onceWithoutMatchingIsAccepted() {
    assertEquals(
      "[]",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).setOnce(Order::getGiftNote)" +
          ".to(\"x\");",
        ORDER,
        "public record OrderChanges(String note) {}"
      )
    );
  }

  @Test
  @DisplayName(
    "setOnce(...).from(...) of a property whose class has no equals of its own is refused, naming the class, and one" +
      " of a record is not"
  )
  void setOnceFromNeedsAnEquals() {
    final var order = """
      public class Order {
        private Long id;
        private Point spot;
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public Point getSpot() { return spot; }
        public void setSpot(Point v) { spot = v; }
      }
      """;
    final var mapper =
      "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).matching(Order::getId)" +
      ".setOnce(Order::getSpot).from(OrderChanges::spot);";
    assertEquals(
      """
      Mappers.M cannot tell whether a spot sent for a held Order is the one it has: setOnce(Order::getSpot) refuses another value, and Point has no equals

        WRITE  public boolean equals(Object other)
               and hashCode(), in Point; or make Point a record
        OR     .setOnce(Order::getSpot).fromService(…)
               a method of a service of yours""",
      refused(
        mapper,
        order,
        "public class Point { public int x; }",
        "public record OrderChanges(Long id, Point spot) {}"
      )
    );
    assertEquals(
      "[]",
      refused(mapper, order, "public record Point(int x) {}", "public record OrderChanges(Long id, Point spot) {}")
    );
    assertEquals(
      "[]",
      refused(
        mapper,
        order,
        "public class Point { public int x; public boolean equals(Object other) { return other instanceof Point p &&" +
          " p.x == x; } public int hashCode() { return x; } }",
        "public record OrderChanges(Long id, Point spot) {}"
      )
    );
  }

  @Test
  @DisplayName(
    "an updater with a matching says where a new element gets each property, or is refused naming the one it gives" +
      " none"
  )
  void aNewElementGetsEveryProperty() {
    assertEquals(
      """
      Mappers.M cannot make a new Order: nothing sets its giftNote

        FIELD     TYPE    CHANGED BY
        giftNote  String  nothing: OrderChanges has no giftNote

        WRITE  .setOnce(Order::getGiftNote).fromService(…)
               a method of a service of yours
        OR     .setOnce(Order::getGiftNote).to(…)
               a fixed value
        OR     .protect(Order::getGiftNote)
               leaves it as new Order() makes it""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).matching(Order::getId);",
        ORDER,
        "public record OrderChanges(Long id, String note) {}"
      )
    );
    assertEquals(
      "[]",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).matching(Order::getId)" +
          ".setOnce(Order::getGiftNote).to(null);",
        ORDER,
        "public record OrderChanges(Long id, String note) {}"
      )
    );
    assertEquals(
      "[]",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).matching(Order::getId)" +
          ".protect(Order::getGiftNote);",
        ORDER,
        "public record OrderChanges(Long id, String note) {}"
      )
    );
    assertEquals(
      """
      Mappers.M cannot make a new Order: nothing sets its giftNote

        FIELD     TYPE    CHANGED BY
        giftNote  String  nothing: OrderChanges has no giftNote

        WRITE  .setOnce(Order::getGiftNote).fromService(…)
               a method of a service of yours
        OR     .setOnce(Order::getGiftNote).to(…)
               a fixed value""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).matching(Order::getId);",
        ORDER.replace("private Long id;", "private Long id; public Order(Long id) { this.id = id; }"),
        "public record OrderChanges(Long id, String note) {}"
      )
    );
    assertEquals(
      "[]",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class);",
        ORDER,
        "public record OrderChanges(String note) {}"
      )
    );
  }

  @Test
  @DisplayName("a protected property the sent class names is refused: protect guards it")
  void protectGuards() {
    assertEquals(
      """
      Mappers.M cannot use OrderChanges.note: protect(Order::getNote) says no change writes it

        WRITE  .ignoring(OrderChanges::note)
               nothing reads it
        OR     take note out of OrderChanges
        OR     take it out of protect""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).protect(Order::getNote);",
        ORDER,
        "public record OrderChanges(String note) {}"
      )
    );
  }

  @Test
  @DisplayName("set(...).to(null) in an updater is refused, saying why")
  void toNullRefused() {
    assertEquals(
      """
      Mappers.M cannot write .set(Order::getGiftNote).to(null): it would clear the property on every change

        WRITE  take .set(Order::getGiftNote).to(null) out
               a property no line names is left as it is

        To clear it in one change, call order.setGiftNote(null) in your service.""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).set(Order::getGiftNote)" +
          ".to(null);",
        ORDER,
        "public record OrderChanges(String note) {}"
      )
    );
  }

  @Test
  @DisplayName("a primitive in the sent class is refused, since a change cannot leave it out")
  void aPrimitiveSentIsRefused() {
    assertEquals(
      """
      Mappers.M cannot tell whether OrderChanges.count was sent: an int left out arrives as 0

        WRITE  Integer count
               in place of int count

      Mappers.M cannot use OrderChanges.count: Order has no count

        WRITE  int count
               in Order, with its setter
        OR     .ignoring(OrderChanges::count)
               read in your service
        OR     take count out of OrderChanges""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).protect(Order::getId);",
        ORDER,
        "public record OrderChanges(String note, String giftNote, int count) {}"
      )
    );
  }

  @Test
  @DisplayName(
    "a property named in ignoring is sent and not read, which leaves nothing to refuse, a primitive included"
  )
  void ignoringAccounts() {
    assertEquals(
      "[]",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class)" +
          ".protect(Order::getId, Order::getGiftNote).ignoring(OrderChanges::version, OrderChanges::count);",
        ORDER,
        "public record OrderChanges(String note, Long version, int count) {}"
      )
    );
  }

  @Test
  @DisplayName("ignoring refuses a property the mapper reads, and one of a class the sent class does not reach")
  void ignoringRefusals() {
    assertEquals(
      """
      Mappers.M cannot ignore OrderChanges.note: it is read by name into Order.note

        WRITE  take OrderChanges::note out of ignoring(...)
        OR     take it out of what is sent""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class)" +
          ".protect(Order::getId, Order::getGiftNote).ignoring(OrderChanges::note);",
        ORDER,
        "public record OrderChanges(String note) {}"
      )
    );
    assertEquals(
      """
      Mappers.M cannot ignore Point.x: OrderChanges does not reach Point

        WRITE  .ignoring(OrderChanges::…)
               a property of OrderChanges or of a class it holds""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class)" +
          ".protect(Order::getId, Order::getGiftNote).ignoring(Point::x);",
        ORDER,
        "public record OrderChanges(String note) {}",
        "public record Point(int x) {}"
      )
    );
  }
}
