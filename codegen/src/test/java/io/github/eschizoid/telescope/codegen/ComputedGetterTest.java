package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A target property the target gives no way to write is refused, unless {@code ignoring} names its
 * source namesake: a DTO sent back into the bean it came from, whose {@code getTotal()} adds up its
 * lines, is refused under {@code map}, {@code mapStrict} and {@code apply}, each refusal offering
 * the {@code ignoring} that leaves the getter alone; a word writing it is refused; the bean into
 * the DTO reads it; and a bean whose getter reads a field of another name, or writes through an
 * adder or into the collection it holds, is converted or refused as before. Each answer is the same
 * on both paths.
 */
class ComputedGetterTest {

  private static final AtomicInteger PACKAGES = new AtomicInteger();

  private static final String[] ORDER = {
    "$.OrderDto",
    "public record OrderDto(String number, java.math.BigDecimal total) {}",
    "$.Order",
    "public class Order {\n" +
    "  private String number;\n" +
    "  private final java.util.List<java.math.BigDecimal> lines = new java.util.ArrayList<>();\n" +
    "  public Order() {}\n" +
    "  public String getNumber() { return number; }\n" +
    "  public void setNumber(final String number) { this.number = number; }\n" +
    "  public void addLine(final java.math.BigDecimal amount) { lines.add(amount); }\n" +
    "  public java.math.BigDecimal getTotal() {\n" +
    "    return lines.stream().reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);\n" +
    "  }\n" +
    "  public String toString() { return number + \",\" + getTotal(); }\n" +
    "}",
  };

  private static final String DTO = "new OrderDto(\"A-1\", new java.math.BigDecimal(\"9.50\"))";

  /** An order numbered B-2 holding one line of 4.25. */
  private static final String HELD =
    "final var order = new Order(); order.setNumber(\"B-2\"); order.addLine(new java.math.BigDecimal(\"4.25\")); ";

  @Test
  @DisplayName("map refuses a total nothing can write, and offers mapStrict with ignoring")
  void mapRefusesItAndOffersIgnoring() throws ReflectiveOperationException {
    final var refusal =
      "M.R cannot write total: Order has no setTotal\n" +
      "\n" +
      "  WRITE  mapStrict(OrderDto.class) … .ignoring(OrderDto::total)\n" +
      "         leaves Order.total alone\n" +
      "  OR     public void setTotal(BigDecimal total)\n" +
      "         in Order";
    assertEquals(
      List.of(refusal, refusal),
      both(
        ORDER,
        "Mapper<OrderDto, Order> R = map(OrderDto.class).to(Order.class);",
        "return \"\" + R.map(" + DTO + ");"
      )
    );
  }

  @Test
  @DisplayName("mapStrict refuses a total nothing can write until ignoring names it, which leaves the getter alone")
  void mapStrictTakesIgnoring() throws ReflectiveOperationException {
    final var refusal =
      "M.R cannot write total: Order has no setTotal\n" +
      "\n" +
      "  WRITE  .ignoring(OrderDto::total)\n" +
      "         leaves Order.total alone\n" +
      "  OR     public void setTotal(BigDecimal total)\n" +
      "         in Order";
    assertEquals(
      List.of(refusal, refusal),
      both(
        ORDER,
        "Mapper<OrderDto, Order> R = mapStrict(OrderDto.class).to(Order.class);",
        "return \"\" + R.map(" + DTO + ");"
      )
    );
    assertEquals(
      List.of("A-1,0", "A-1,0"),
      both(
        ORDER,
        "Mapper<OrderDto, Order> R = mapStrict(OrderDto.class).to(Order.class).ignoring(OrderDto::total);",
        "return \"\" + R.map(" + DTO + ");"
      )
    );
  }

  @Test
  @DisplayName("apply refuses a total nothing can write until ignoring names it, and protect offers ignoring too")
  void applyTakesIgnoring() throws ReflectiveOperationException {
    final var update = HELD + "return \"\" + R.update(order, " + DTO + ");";
    final var refusal =
      "M.R cannot write total: Order has no setTotal\n" +
      "\n" +
      "  WRITE  .ignoring(OrderDto::total)\n" +
      "         leaves Order.total alone\n" +
      "  OR     public void setTotal(BigDecimal total)\n" +
      "         in Order\n" +
      "  OR     take total out of OrderDto";
    assertEquals(
      List.of(refusal, refusal),
      both(ORDER, "Updater<OrderDto, Order> R = apply(OrderDto.class).to(Order.class);", update)
    );
    final var protect =
      "M.R cannot use OrderDto.total: protect(Order::getTotal) says no change writes it\n" +
      "\n" +
      "  WRITE  .ignoring(OrderDto::total)\n" +
      "         nothing reads it\n" +
      "  OR     take total out of OrderDto\n" +
      "  OR     take it out of protect";
    assertEquals(
      List.of(protect, protect),
      both(
        ORDER,
        "Updater<OrderDto, Order> R = apply(OrderDto.class).to(Order.class).protect(Order::getTotal);",
        update
      )
    );
    for (final var chain : List.of(
      "apply(OrderDto.class).to(Order.class).ignoring(OrderDto::total)",
      "apply(OrderDto.class).to(Order.class).protect(Order::getTotal).ignoring(OrderDto::total)"
    )) {
      assertEquals(
        List.of("A-1,4.25", "A-1,4.25"),
        both(ORDER, "Updater<OrderDto, Order> R = " + chain + ";", update),
        chain
      );
    }
  }

  @Test
  @DisplayName("a word writing a total nothing can write is refused, offering no ignoring")
  void aWordWritingItIsRefused() throws ReflectiveOperationException {
    final var refusal =
      "M.R cannot write total: Order has no setTotal\n" +
      "\n" +
      "  WRITE  public void setTotal(BigDecimal total)\n" +
      "         in Order";
    assertEquals(
      List.of(refusal, refusal),
      both(
        ORDER,
        "Mapper<OrderDto, Order> R = map(OrderDto.class).to(Order.class).set(Order::getTotal).from(OrderDto::total);",
        "return \"\" + R.map(" + DTO + ");"
      )
    );
  }

  @Test
  @DisplayName("the bean into the DTO reads the total the bean works out")
  void theBeanIntoTheDtoReadsIt() throws ReflectiveOperationException {
    for (final var chain : List.of(
      "map(Order.class).to(OrderDto.class)",
      "mapStrict(Order.class).to(OrderDto.class)"
    )) {
      assertEquals(
        List.of("OrderDto[number=B-2, total=4.25]", "OrderDto[number=B-2, total=4.25]"),
        both(ORDER, "Mapper<Order, OrderDto> R = " + chain + ";", HELD + "return \"\" + R.map(order);"),
        chain
      );
    }
  }

  /** A bean {@code T} with an id and {@code body}, shown as its id and {@code shown}. */
  private static String bean(final String body, final String shown) {
    return (
      "public class T {\n" +
      "  private String id;\n" +
      "  public T() {}\n" +
      "  public String getId() { return id; }\n" +
      "  public void setId(final String id) { this.id = id; }\n" +
      "  " +
      body +
      "\n" +
      "  public String toString() { return id + \",\" + " +
      shown +
      "; }\n" +
      "}"
    );
  }

  @Test
  @DisplayName("a getter reading a field of another name, with no way to write it, is refused, and ignoring answers it")
  void aGetterOverAFieldOfAnotherNameIsRefused() throws ReflectiveOperationException {
    record Shape(String name, String body, String shown, String sent, String sentValue, String property) {}
    for (final var shape : List.of(
      new Shape(
        "an m prefix",
        "private String mX; public String getX() { return mX; }",
        "mX",
        "String x",
        "\"V\"",
        "x"
      ),
      new Shape(
        "an underscore",
        "private String _x; public String getX() { return _x; }",
        "_x",
        "String x",
        "\"V\"",
        "x"
      ),
      new Shape(
        "an acronym",
        "private String url; public String getURL() { return url; }",
        "url",
        "String URL",
        "\"V\"",
        "URL"
      ),
      new Shape(
        "an is getter over a field named isActive",
        "private boolean isActive; public boolean isActive() { return isActive; }",
        "isActive",
        "boolean active",
        "true",
        "active"
      )
    )) {
      final String[] models = {
        "$.S",
        "public record S(String id, " + shape.sent() + ") {}",
        "$.T",
        bean(shape.body(), shape.shown()),
      };
      final var run = "return \"\" + R.map(new S(\"1\", " + shape.sentValue() + "));";
      final var refused = both(models, "Mapper<S, T> R = map(S.class).to(T.class);", run);
      assertEquals(refused.get(0), refused.get(1), shape.name());
      final var setter = "set" + Character.toUpperCase(shape.property().charAt(0)) + shape.property().substring(1);
      assertTrue(
        refused.get(0).startsWith("M.R cannot write " + shape.property() + ": T has no " + setter + "\n"),
        shape.name() + ": " + refused.get(0)
      );
      final var accessor = shape.sent().startsWith("boolean") ? "active" : shape.property();
      assertTrue(refused.get(0).contains(".ignoring(S::" + accessor + ")"), shape.name() + ": " + refused.get(0));
      final var ignored = both(
        models,
        "Mapper<S, T> R = mapStrict(S.class).to(T.class).ignoring(S::" + accessor + ");",
        run
      );
      assertEquals(ignored.get(0), ignored.get(1), shape.name());
      assertTrue(ignored.get(0).startsWith("1,"), shape.name() + ": " + ignored.get(0));
    }
  }

  @Test
  @DisplayName("a collection written through an adder or in place, behind a getter of another field, is written")
  void aCollectionBehindAnotherFieldIsWritten() throws ReflectiveOperationException {
    final String[] adder = {
      "$.L2",
      "public class L2 { private String s; public String getS() { return s; } public void setS(final String s) { this.s = s; } public String toString() { return s; } }",
      "$.L2d",
      "public record L2d(String s) {}",
      "$.O2d",
      "public record O2d(String n, java.util.List<L2d> lines) {}",
      "$.Order2",
      "public class Order2 {\n" +
      "  private String n;\n" +
      "  private final java.util.List<L2> items = new java.util.ArrayList<>();\n" +
      "  public Order2() {}\n" +
      "  public String getN() { return n; }\n" +
      "  public void setN(final String n) { this.n = n; }\n" +
      "  public java.util.List<L2> getLines() { return java.util.Collections.unmodifiableList(items); }\n" +
      "  public void addLine(final L2 line) { items.add(line); }\n" +
      "  public String toString() { return n + items; }\n" +
      "}",
    };
    assertEquals(
      List.of("A[mug]", "A[mug]"),
      both(
        adder,
        "Mapper<O2d, Order2> R = map(O2d.class).to(Order2.class);",
        "return \"\" + R.map(new O2d(\"A\", java.util.List.of(new L2d(\"mug\"))));"
      )
    );
    final String[] live = {
      "$.S",
      "public record S(String id, java.util.List<String> x) {}",
      "$.T",
      bean(
        "private final java.util.List<String> items = new java.util.ArrayList<>(); public java.util.List<String> getX() { return items; }",
        "items"
      ),
    };
    final var changed = both(
      live,
      "Updater<S, T> R = apply(S.class).to(T.class);",
      "return \"\" + R.update(new T(), new S(\"1\", java.util.List.of(\"V\")));"
    );
    assertEquals(changed.get(0), changed.get(1));
    assertTrue(!changed.get(0).contains("cannot") && changed.get(0).contains("V"), changed.get(0));
  }

  @Test
  @DisplayName("an adder and a collection the getter hands out are ways to write, so ignoring their source is refused")
  void anAdderOrALiveCollectionIsAWayToWrite() throws ReflectiveOperationException {
    final var refusal =
      "M.R cannot ignore S.x: T.x is filled from it\n" + "\n" + "  WRITE  take S::x out of ignoring(...)";
    for (final var shape : List.of(
      new String[] {
        "public record S(String id, java.util.List<String> x) {}",
        "private final java.util.List<String> h = new java.util.ArrayList<>(); " +
        "public java.util.List<String> getX() { return java.util.Collections.unmodifiableList(h); } " +
        "public void addX(final String s) { h.add(s); }",
        "java.util.List.of(\"V\")",
      },
      new String[] {
        "public record S(String id, java.util.List<String> x) {}",
        "private final java.util.List<String> h = new java.util.ArrayList<>(); " +
        "public java.util.List<String> getX() { return h; }",
        "java.util.List.of(\"V\")",
      },
      new String[] {
        "public record S(String id, java.util.Map<String, String> x) {}",
        "private final java.util.Map<String, String> h = new java.util.HashMap<>(); " +
        "public java.util.Map<String, String> getX() { return h; }",
        "java.util.Map.of(\"k\", \"V\")",
      }
    )) {
      final String[] models = { "$.S", shape[0], "$.T", bean(shape[1], "h") };
      assertEquals(
        List.of(refusal, refusal),
        both(
          models,
          "Mapper<S, T> R = mapStrict(S.class).to(T.class).ignoring(S::x);",
          "return \"\" + R.map(new S(\"1\", " + shape[2] + "));"
        ),
        shape[1]
      );
    }
  }

  @Test
  @DisplayName("a property written into one target and only read from another is offered no ignoring, which it refuses")
  void ignoringIsOfferedOnlyWhereItWorks() throws ReflectiveOperationException {
    final String[] models = {
      "$.P",
      "public record P(String n, String x) {}",
      "$.S",
      "public record S(P a, P b) {}",
      "$.Wr",
      "public class Wr { String n, x; public String getN() { return n; } public void setN(final String s) { n = s; } " +
      "public String getX() { return x; } public void setX(final String s) { x = s; } " +
      "public String toString() { return n + x; } }",
      "$.Co",
      "public class Co { String n; public String getN() { return n; } public void setN(final String s) { n = s; } " +
      "public String getX() { return \"c\" + n; } public String toString() { return n; } }",
      "$.T",
      "public class T { Wr a; Co b; public Wr getA() { return a; } public void setA(final Wr w) { a = w; } " +
      "public Co getB() { return b; } public void setB(final Co c) { b = c; } }",
    };
    final var run = "return \"\" + R.map(new S(new P(\"1\", \"V\"), new P(\"2\", \"W\")));";
    final var setter =
      "M.R cannot write x: Co has no setX\n" + "\n" + "  WRITE  public void setX(String x)\n" + "         in Co";
    assertEquals(List.of(setter, setter), both(models, "Mapper<S, T> R = map(S.class).to(T.class);", run));
    final var refused =
      "M.R cannot ignore P.x: a property of its name is filled from it\n" +
      "\n" +
      "  WRITE  take P::x out of ignoring(...)";
    assertEquals(
      List.of(refused, refused),
      both(models, "Mapper<S, T> R = mapStrict(S.class).to(T.class).ignoring(P::x);", run)
    );
  }

  /**
   * What the class {@code M}, declaring {@code field} and {@code static String run()} with {@code
   * body}, beside {@code models}, gives on each path, the generated first: what {@code run}
   * returns, or the refusal, the processor's at compile time and the runtime path's when the field
   * is first used, the package left out of each.
   */
  private static List<String> both(final String[] models, final String field, final String body)
    throws ReflectiveOperationException {
    final var files = new ArrayList<>(List.of(models));
    files.add("$.M");
    files.add(
      "import static io.github.eschizoid.telescope.Telescope.*;\n" +
        "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
        "import io.github.eschizoid.telescope.conversion.Updater;\n" +
        "public class M {\n" +
        "  public static final " +
        field +
        "\n" +
        "  public static String run() { " +
        body +
        " }\n" +
        "}"
    );
    final var written = files.toArray(String[]::new);
    final var out = new ArrayList<String>();
    for (final var processed : List.of(true, false)) {
      final var p = PACKAGE + ".cgt" + PACKAGES.incrementAndGet();
      final var compilation = ProcessorHarness.compileFully(
        processed ? List.of(new MapperProcessor()) : List.of(),
        List.of("-parameters"),
        sourcesOf(p, written)
      );
      if (!compilation.success()) {
        assertTrue(processed, compilation::errorMessages);
        // javac indents each line of a processor's message after the first by two spaces.
        out.add(compilation.errors().getFirst().getMessage(Locale.ROOT).replace("\n  ", "\n").replace(p + ".", ""));
        continue;
      }
      String answer;
      try {
        answer = String.valueOf(loadedApart(compilation).get(p + ".M").getMethod("run").invoke(null));
      } catch (final InvocationTargetException e) {
        Throwable cause = e.getCause();
        while (cause instanceof ExceptionInInitializerError && cause.getCause() != null) cause = cause.getCause();
        answer = cause.getMessage();
      }
      out.add(answer.replace(p + ".", ""));
    }
    return out;
  }
}
