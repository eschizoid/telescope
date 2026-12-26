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
              return Mappers.M.needs().toString();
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
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), array);
    final var errors = new ArrayList<String>();
    // javac indents each line of a message after the first by two spaces.
    for (final var error : processed.errors()) errors.add(error.getMessage(Locale.ROOT).replace("\n  ", "\n"));
    // A mapper the runtime path accepts answers what it needs, and the processor refuses nothing.
    final var accepted = atRuntime.startsWith("[");
    assertEquals(
      accepted ? List.of() : List.of(atRuntime),
      errors,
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

          OrderChanges.version  Long
          Order                 has no version

          Write  Long version                      in Order, with its setter
          or     .except(OrderChanges::version)    read in your service
          or     take version out of OrderChanges""",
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
      Mappers.M: a change writes Order.total, and Order has no setter for it
        Add setTotal(...) to Order, or take total out of OrderChanges""",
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
      Mappers.M: Point is a record, and apply(...) changes the object it is given
        Make Point a class with a setter for each property it changes, or build a new one with \
      map(PointChanges.class).to(Point.class)""",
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
      Mappers.M: set writes Order::getNote, which protect(Order::getNote) says no change writes
        Keep one of the two""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).set(Order::getNote)" +
          ".to(\"x\").protect(Order::getNote, Order::getId, Order::getGiftNote);",
        ORDER,
        "public record OrderChanges() {}"
      )
    );
  }

  @Test
  @DisplayName("a held key and a sent key that can never be equal are refused as the mapper is declared")
  void keysNeverEqualRefused() {
    assertEquals(
      """
      Mappers.M: matching(Order::getId) compares a Long with OrderChanges.id, a Boolean, and the two are never equal
        Name keys of one type, as matching(Order::getId).from(...)""",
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
      Mappers.M: setOnce(Order::getSpot).from(...) refuses a held element another spot, and Point has no equals of its own to tell whether one sent is the same
        Give Point an equals, or write setOnce(Order::getSpot).using(...)""",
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
  }

  @Test
  @DisplayName(
    "an updater with a matching says where a new element gets each property, or is refused naming the one it gives" +
      " none"
  )
  void aNewElementGetsEveryProperty() {
    assertEquals(
      """
      Mappers.M cannot make a new Order: nothing gives it a giftNote

          OrderChanges    has no giftNote
          Order.giftNote  String

          Write  .setOnce(Order::getGiftNote).using(…)  a method of an object of yours, or .from(…), or .to(null)
          or     .protect(Order::getGiftNote)           what new Order() gives it""",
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
      Mappers.M cannot make a new Order: nothing gives it a giftNote

          OrderChanges    has no giftNote
          Order.giftNote  String

          Write  .setOnce(Order::getGiftNote).using(…)  a method of an object of yours, or .from(…), or .to(null)""",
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
      Mappers.M: OrderChanges.note is sent, and protect(Order::getNote) says no change writes it
        Take note out of OrderChanges, or out of protect""",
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
      Mappers.M: set(Order::getGiftNote).to(null) would clear the property on every change, and a property \
      nothing names is left as it is
        Leave it out to keep what it holds, or clear it in your service""",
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
      Mappers.M: OrderChanges.count is an int, so a change cannot leave it out
        Make it an Integer

      Mappers.M cannot use OrderChanges.count: Order has no count

          OrderChanges.count  int
          Order               has no count

          Write  int count                       in Order, with its setter
          or     .except(OrderChanges::count)    read in your service
          or     take count out of OrderChanges""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class).protect(Order::getId);",
        ORDER,
        "public record OrderChanges(String note, String giftNote, int count) {}"
      )
    );
  }

  @Test
  @DisplayName("a property named in except is sent and not read, which leaves nothing to refuse, a primitive included")
  void exceptAccounts() {
    assertEquals(
      "[]",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class)" +
          ".protect(Order::getId, Order::getGiftNote).except(OrderChanges::version, OrderChanges::count);",
        ORDER,
        "public record OrderChanges(String note, Long version, int count) {}"
      )
    );
  }

  @Test
  @DisplayName("except refuses a property the mapper reads, and one of a class the sent class does not reach")
  void exceptRefusals() {
    assertEquals(
      """
      Mappers.M cannot leave out OrderChanges::note: it is read by name into Order.note

          Write  take OrderChanges::note out of except
          or     take it out of what is sent""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class)" +
          ".protect(Order::getId, Order::getGiftNote).except(OrderChanges::note);",
        ORDER,
        "public record OrderChanges(String note) {}"
      )
    );
    assertEquals(
      """
      Mappers.M: except(Point::x) names a property of Point, a class OrderChanges does not reach through its \
      properties
        Name a property of OrderChanges, or of a class one of its properties holds""",
      refused(
        "Updater<OrderChanges, Order> M = apply(OrderChanges.class).to(Order.class)" +
          ".protect(Order::getId, Order::getGiftNote).except(Point::x);",
        ORDER,
        "public record OrderChanges(String note) {}",
        "public record Point(int x) {}"
      )
    );
  }
}
