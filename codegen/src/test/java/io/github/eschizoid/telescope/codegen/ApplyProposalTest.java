package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What each refusal of {@code apply(...).to(...)} proposes works: the refused program is refused in
 * the words pinned, and the program the proposal makes of it compiles with the processor and
 * without it, and its updater runs on both paths.
 */
class ApplyProposalTest {

  private static final String HEAD = """
    package fix;

    import static io.github.eschizoid.telescope.Telescope.apply;

    import io.github.eschizoid.telescope.conversion.Updater;
    import java.time.LocalDate;
    import java.util.*;

    """;

  /**
   * A class {@code M} holding the updater {@code U}, initialised by {@code chain}, beside the
   * classes {@code model} declares, nested in class {@code C}, and a method {@code run} that
   * replaces a held object built by {@code held} with a sent one built by {@code sent} and prints
   * it, and a method {@code refusal} giving the runtime path's refusal of the updater, or {@code
   * none}.
   */
  private static String program(final String model, final String chain, final String held, final String sent) {
    return (
      HEAD +
      "public class C {\n" +
      model +
      "\n  public static String run() {\n" +
      "    final var held = " +
      held +
      ";\n" +
      "    M.U.replace(held, " +
      sent +
      ");\n" +
      "    return String.valueOf(held);\n" +
      "  }\n\n" +
      "  public static String refusal() {\n" +
      "    try {\n" +
      "      M.U.explain();\n" +
      "      return \"none\";\n" +
      "    } catch (RuntimeException e) {\n" +
      "      return e.getMessage();\n" +
      "    }\n" +
      "  }\n" +
      "}\n\n" +
      "interface M {\n" +
      "  Updater<C.S, C.H> U = " +
      chain +
      ";\n" +
      "}\n"
    );
  }

  /** Asserts {@code broken} is refused, on both paths, in {@code words}. */
  private static void refused(final String broken, final String words) {
    final var processed = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      ProcessorHarness.source("fix.C", broken)
    );
    assertFalse(processed.success(), "the processor refuses the program");
    final var errors = processed
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .map(d -> d.getMessage(null).replace("\n  ", "\n"))
      .collect(Collectors.joining("\n"));
    assertEquals(words, errors);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), ProcessorHarness.source("fix.C", broken));
    assertTrue(plain.success(), () -> "the program compiles without the processor: " + plain.errorMessages());
    assertEquals(words, ApplyColumns.run(ApplyColumns.loader(plain), "fix.C", "refusal"));
  }

  /**
   * Asserts {@code fixed} compiles on both paths and its {@code run} prints {@code printed} on
   * each.
   */
  private static void works(final String fixed, final String printed) {
    final var columns = new ApplyColumns(ProcessorHarness.source("fix.C", fixed));
    assertTrue(columns.processed.generated().containsKey("fix.M_U"), columns.processed.generated().keySet()::toString);
    assertEquals(printed, ApplyColumns.run(columns.runtime, "fix.C", "run"));
    assertEquals(printed, ApplyColumns.run(columns.generated, "fix.C", "run"));
  }

  private static final String HELD = """
      public static class H {
        private String name = "old";
        private N n = new N();
        public String getName() { return name; }
        public void setName(String v) { name = v; }
        public N getN() { return n; }
        public void setN(N v) { n = v; }
        public String toString() { return name + " " + n.getA(); }
      }
      public static class N {
        private String a = "a";
        public String getA() { return a; }
        public void setA(String v) { a = v; }
      }
    """;

  @Test
  @DisplayName("a nested sent property nothing reads: take it out of the class sending it")
  void nestedUnread() {
    refused(
      program(
        HELD + "  public record NE(String a, String c) {}\n  public record S(String name, NE n) {}\n",
        "apply(C.S.class).to(C.H.class)",
        "new H()",
        "new S(\"new\", new NE(\"x\", \"y\"))"
      ),
      "M.U cannot use S.n.c: N has no c\n" +
        "\n" +
        "  WRITE  String c\n" +
        "         in N, with its setter\n" +
        "  OR     .ignoring(NE::c)\n" +
        "         read in your service\n" +
        "  OR     take c out of NE"
    );
    works(
      program(
        HELD + "  public record NE(String a, String c) {}\n  public record S(String name, NE n) {}\n",
        "apply(C.S.class).to(C.H.class).ignoring(C.NE::c)",
        "new H()",
        "new S(\"new\", new NE(\"x\", \"y\"))"
      ),
      "new x"
    );
    works(
      program(
        HELD + "  public record NE(String a) {}\n  public record S(String name, NE n) {}\n",
        "apply(C.S.class).to(C.H.class)",
        "new H()",
        "new S(\"new\", new NE(\"x\"))"
      ),
      "new x"
    );
  }

  @Test
  @DisplayName("a protected property still sent: take it out of the class sending it")
  void protectedStillSent() {
    refused(
      program(
        HELD + "  public record NE(String a) {}\n  public record S(String name, NE n) {}\n",
        "apply(C.S.class).to(C.H.class).protect(C.H::getN)",
        "new H()",
        "new S(\"new\", new NE(\"x\"))"
      ),
      "M.U cannot use S.n: protect(H::getN) says no change writes it\n" +
        "\n" +
        "  WRITE  .ignoring(S::n)\n" +
        "         nothing reads it\n" +
        "  OR     take n out of S\n" +
        "  OR     take it out of protect"
    );
    works(
      program(
        HELD + "  public record S(String name) {}\n",
        "apply(C.S.class).to(C.H.class).protect(C.H::getN)",
        "new H()",
        "new S(\"new\")"
      ),
      "new a"
    );
  }

  private static final String PRICED = """
      public record Money(String amount) {}
      public static class H {
        private String name = "old";
        private Money price = new Money("1");
        public String getName() { return name; }
        public void setName(String v) { name = v; }
        public Money getPrice() { return price; }
        public void setPrice(Money v) { price = v; }
        public String toString() { return name + " " + price.amount(); }
      }
      public record S(String name, Money price) {}
    """;

  @Test
  @DisplayName("a held record: hand the sent one across, or protect it and stop sending it")
  void heldRecord() {
    refused(
      program(PRICED, "apply(C.S.class).to(C.H.class)", "new H()", "new S(\"new\", new Money(\"10\"))"),
      "M.U cannot change H.price: Money is a record\n" +
        "\n" +
        "  WRITE  .set(H::getPrice).from(S::price)\n" +
        "         puts the Money that was sent in its place\n" +
        "  OR     take price out of S"
    );
    works(
      program(
        PRICED,
        "apply(C.S.class).to(C.H.class).set(C.H::getPrice).from(C.S::price)",
        "new H()",
        "new S(\"new\", new Money(\"10\"))"
      ),
      "new 10"
    );
    works(
      program(
        PRICED.replace("public record S(String name, Money price) {}", "public record S(String name) {}"),
        "apply(C.S.class).to(C.H.class).protect(C.H::getPrice)",
        "new H()",
        "new S(\"new\")"
      ),
      "new 1"
    );
  }

  private static final String TAGGED = """
      public static class H {
        private String name = "old";
        private Set<String> tags = new HashSet<>(Set.of("a"));
        public String getName() { return name; }
        public void setName(String v) { name = v; }
        public Set<String> getTags() { return tags; }
        public void setTags(Set<String> v) { tags = v; }
        public String toString() { return name + " " + tags; }
      }
      public record S(String name, List<String> tags) {}
    """;

  @Test
  @DisplayName("an each over strings: take out the each, and the list is written as values")
  void eachOfValues() {
    final var broken = program(
      TAGGED,
      "apply(C.S.class).to(C.H.class).each(C.H::getTags, TAG)",
      "new H()",
      "new S(\"new\", List.of(\"x\"))"
    ).replace(
      "interface M {\n",
      "interface M {\n  Updater<String, String> TAG = apply(String.class).to(String.class);\n"
    );
    refused(
      broken,
      "M.U cannot use each for tags: its elements are String, and an updater changes a class of yours\n" +
        "\n" +
        "  WRITE  take .each(H::getTags, M.TAG) out\n" +
        "         tags is then replaced by the tags sent"
    );
    works(program(TAGGED, "apply(C.S.class).to(C.H.class)", "new H()", "new S(\"new\", List.of(\"x\"))"), "new [x]");
  }

  private static final String CART = """
      public static class Line {
        private Long id;
        private int qty;
        public Line() {}
        public Line(Long id, int qty) { this.id = id; this.qty = qty; }
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public int getQty() { return qty; }
        public void setQty(int v) { qty = v; }
        public String toString() { return id + "x" + qty; }
      }
      public record LE(Long id, Integer qty) {}
      public static class Cart {
        private List<Line> lines = new ArrayList<>(List.of(new Line(1L, 1)));
        public List<Line> getLines() { return lines; }
        public void setLines(List<Line> v) { lines = v; }
      }
      public static class H {
        private Cart cart = new Cart();
        public Cart getCart() { return cart; }
        public void setCart(Cart v) { cart = v; }
        public String toString() { return "" + cart.getLines(); }
      }
    """;

  @Test
  @DisplayName("lines of another class in a nested object: make the two hold one class")
  void nestedElementsDiffer() {
    refused(
      program(
        CART + "  public record CE(List<LE> lines) {}\n  public record S(CE cart) {}\n",
        "apply(C.S.class).to(C.H.class)",
        "new H()",
        "new S(new CE(List.of(new LE(1L, 9))))"
      ),
      "M.U cannot write H.cart.lines: S.cart.lines holds LE, and H.cart.lines holds Line\n" +
        "\n" +
        "  WRITE  …\n" +
        "         the two of one class"
    );
    works(
      program(
        CART + "  public record CE(List<Line> lines) {}\n  public record S(CE cart) {}\n",
        "apply(C.S.class).to(C.H.class)",
        "new H()",
        "new S(new CE(List.of(new Line(1L, 9))))"
      ),
      "[1x9]"
    );
  }

  private static final String COUNTED = """
      public static class H {
        private String name = "old";
        private int count = 1;
        public String getName() { return name; }
        public void setName(String v) { name = v; }
        public int getCount() { return count; }
        public String toString() { return name + " " + count; }
      }
    """;

  @Test
  @DisplayName("a property with no setter: add one, or protect it and stop sending it")
  void noSetter() {
    refused(
      program(
        COUNTED + "  public record S(String name, Integer count) {}\n",
        "apply(C.S.class).to(C.H.class)",
        "new H()",
        "new S(\"new\", 2)"
      ),
      "M.U cannot write count: H has no setCount\n" +
        "\n" +
        "  WRITE  .ignoring(S::count)\n" +
        "         leaves H.count alone\n" +
        "  OR     public void setCount(int count)\n" +
        "         in H\n" +
        "  OR     take count out of S"
    );
    works(
      program(
        COUNTED.replace(
            "public int getCount() { return count; }",
            "public int getCount() { return count; }\n    public void setCount(int v) { count = v; }"
          ) +
          "  public record S(String name, Integer count) {}\n",
        "apply(C.S.class).to(C.H.class)",
        "new H()",
        "new S(\"new\", 2)"
      ),
      "new 2"
    );
    works(
      program(
        COUNTED + "  public record S(String name) {}\n",
        "apply(C.S.class).to(C.H.class).protect(C.H::getCount)",
        "new H()",
        "new S(\"new\")"
      ),
      "new 1"
    );
  }

  private static final String RANKED = """
      public static class Ranks { public Integer rank(S s) { return 5; } }
      public static class H {
        private String name = "old";
        private Integer rank = 1;
        public String getName() { return name; }
        public void setName(String v) { name = v; }
        public Integer getRank() { return rank; }
        public void setRank(Integer v) { rank = v; }
        public String toString() { return name + " " + rank; }
      }
      public record S(String name) {}
    """;

  @Test
  @DisplayName("a setOnce with no matching leaves a held object's property as it is")
  void onceUnmatched() {
    works(
      program(RANKED, "apply(C.S.class).to(C.H.class).setOnce(C.H::getRank).to(9)", "new H()", "new S(\"new\")"),
      "new 1"
    );
  }

  @Test
  @DisplayName("a property of a type map does not convert: the line map proposes, or protect it and stop sending it")
  void typesDiffer() {
    final var counted = COUNTED.replace(
      "public int getCount() { return count; }",
      "public int getCount() { return count; }\n    public void setCount(int v) { count = v; }"
    );
    refused(
      program(
        counted + "  public record S(String name, LocalDate count) {}\n",
        "apply(C.S.class).to(C.H.class)",
        "new H()",
        "new S(\"new\", LocalDate.of(2026, 1, 2))"
      ),
      "M.U cannot write H.count: S.count is a LocalDate, and H.count is an int\n" +
        "\n" +
        "  FIELD  TYPE  CHANGED BY\n" +
        "  count  int   S.count, a LocalDate\n" +
        "\n" +
        "  WRITE  .set(H::getCount).from(S::count, …)\n" +
        "         a static method of yours that takes a LocalDate and gives an Integer\n" +
        "  OR     take count out of S"
    );
    works(
      program(
        counted + "  public record S(String name, String count) {}\n",
        "apply(C.S.class).to(C.H.class)",
        "new H()",
        "new S(\"new\", \"2\")"
      ),
      "new 2"
    );
    works(
      program(
        COUNTED + "  public record S(String name) {}\n",
        "apply(C.S.class).to(C.H.class).protect(C.H::getCount)",
        "new H()",
        "new S(\"new\")"
      ),
      "new 1"
    );
  }

  @Test
  @DisplayName("an update through an each whose updater has no matching: add the matching it names")
  void eachUnmatched() {
    final var model =
      CART.replace(
        "public static class H {\n    private Cart cart = new Cart();",
        "public static class H {\n    private List<Line> lines = new ArrayList<>(List.of(new Line(1L, 1)));"
      ).replace(
        "public Cart getCart() { return cart; }\n    public void setCart(Cart v) { cart = v; }\n    public String toString() { return \"\" + cart.getLines(); }",
        "public List<Line> getLines() { return lines; }\n    public void setLines(List<Line> v) { lines = v; }\n    public String toString() { return \"\" + lines; }"
      ) +
      "  public record S(List<LE> lines) {}\n" +
      "  public static String update() {\n" +
      "    final var held = new H();\n" +
      "    try {\n" +
      "      M.U.update(held, new S(List.of(new LE(1L, 9))));\n" +
      "    } catch (IllegalStateException e) {\n" +
      "      return e.getMessage();\n" +
      "    }\n" +
      "    return String.valueOf(held);\n" +
      "  }\n";
    final var broken = program(
      model,
      "apply(C.S.class).to(C.H.class).each(C.H::getLines, LINE)",
      "new H()",
      "new S(List.of())"
    ).replace("interface M {\n", "interface M {\n  Updater<C.LE, C.Line> LINE = apply(C.LE.class).to(C.Line.class);\n");
    final var columns = new ApplyColumns(ProcessorHarness.source("fix.C", broken));
    final var words =
      "M.U cannot update H.lines: M.LINE has no matching(...), so nothing says which held Line a sent LE means\n" +
      "\n" +
      "  WRITE  .matching(Line::getId)\n" +
      "         in M.LINE\n" +
      "  OR     replace in place of update\n" +
      "         it writes every element anew";
    assertEquals(words, ApplyColumns.run(columns.runtime, "fix.C", "update"));
    assertEquals(words, ApplyColumns.run(columns.generated, "fix.C", "update"));
    final var fixed = broken.replace(
      "apply(C.LE.class).to(C.Line.class);",
      "apply(C.LE.class).to(C.Line.class).matching(C.Line::getId);"
    );
    final var working = new ApplyColumns(ProcessorHarness.source("fix.C", fixed));
    assertEquals("[1x9]", ApplyColumns.run(working.runtime, "fix.C", "update"));
    assertEquals("[1x9]", ApplyColumns.run(working.generated, "fix.C", "update"));
  }
}
