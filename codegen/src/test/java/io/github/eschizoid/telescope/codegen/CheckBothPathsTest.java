package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code check} on both paths, into a record and into a bean, for each kind of value the guide
 * names: text that is no number or no constant, a step that cannot parse, a bean's refusal, a list,
 * a set, a map, a missing value for a primitive and a constructor's refusal; and a failure met
 * after a refusal wherever it is met, a step of an updater an {@code each} names, a mapper a lambda
 * calls, a lambda's parse into a record, into a bean, nested and in an element, and an object
 * {@code fromService} asks, whose own failure is thrown. Both paths give the same problems, kept
 * failures and warnings in the same order, and an object one of whose values is refused is never
 * built.
 */
class CheckBothPathsTest {

  private static ApplyColumns columns;

  private static final String HEAD =
    "import static io.github.eschizoid.telescope.Telescope.map;\n\n" +
    "import io.github.eschizoid.telescope.conversion.*;\n" +
    "import java.math.BigDecimal;\nimport java.time.LocalDate;\nimport java.util.*;\n\n";

  private static String bean(final String name, final String... properties) {
    final var out = new StringBuilder("package ck;\n\n" + HEAD + "public class " + name + " {\n");
    for (var i = 0; i < properties.length; i += 2) {
      final var type = properties[i];
      final var prop = properties[i + 1];
      final var cap = Character.toUpperCase(prop.charAt(0)) + prop.substring(1);
      out.append("  private ").append(type).append(' ').append(prop).append(";\n");
      out
        .append("  public ")
        .append(type)
        .append(" get")
        .append(cap)
        .append("() { return ")
        .append(prop)
        .append("; }\n");
      out
        .append("  public void set")
        .append(cap)
        .append("(final ")
        .append(type)
        .append(" v) { this.")
        .append(prop)
        .append(" = v; }\n");
    }
    return out.append("}\n").toString();
  }

  @BeforeAll
  static void compile() {
    columns = new ApplyColumns(
      List.of("-parameters"),
      ProcessorHarness.source("ck.Kind", "package ck;\n\npublic enum Kind { A, B }\n"),
      ProcessorHarness.source("ck.Line", "package ck;\n\npublic record Line(String sku, String quantity) {}\n"),
      ProcessorHarness.source(
        "ck.Row",
        "package ck;\n\n" +
          HEAD +
          "public record Row(String count, String kind, String day, List<Line> lines, Set<String> codes," +
          " Map<String, String> prices, Integer qty) {}\n"
      ),
      ProcessorHarness.source(
        "ck.LineR",
        "package ck;\n\nimport java.math.BigDecimal;\n\npublic record LineR(String sku, int quantity, BigDecimal price) {}\n"
      ),
      ProcessorHarness.source(
        "ck.RowR",
        "package ck;\n\n" +
          HEAD +
          "public record RowR(int count, Kind kind, LocalDate day, List<LineR> lines, Set<Integer> codes," +
          " Map<String, Integer> prices, int qty) {}\n"
      ),
      ProcessorHarness.source("ck.LineB", bean("LineB", "String", "sku", "int", "quantity", "BigDecimal", "price")),
      ProcessorHarness.source(
        "ck.RowB",
        bean(
          "RowB",
          "int",
          "count",
          "Kind",
          "kind",
          "LocalDate",
          "day",
          "List<LineB>",
          "lines",
          "Set<Integer>",
          "codes",
          "Map<String, Integer>",
          "prices",
          "int",
          "qty"
        )
      ),
      ProcessorHarness.source(
        "ck.Prices",
        "package ck;\n\n" +
          HEAD +
          "public class Prices {\n" +
          "  public BigDecimal price(final Line line) {\n" +
          "    if (line.sku().startsWith(\"BAG\")) return BigDecimal.TEN;\n" +
          "    throw new RefusedValueException(\"sku\", \"no product with SKU \" + line.sku());\n" +
          "  }\n" +
          "}\n"
      ),
      ProcessorHarness.source("ck.Count", "package ck;\n\npublic record Count(String n) {}\n"),
      ProcessorHarness.source(
        "ck.Guarded",
        "package ck;\n\n" +
          HEAD +
          "public final class Guarded {\n" +
          "  private final int n;\n" +
          "  public Guarded(final int n) {\n" +
          "    if (n > 9) throw new RefusedValueException(\"n\", \"too many\");\n" +
          "    this.n = n;\n" +
          "  }\n" +
          "  public int getN() { return n; }\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "ck.M",
        "package ck;\n\n" +
          HEAD +
          "public interface M {\n" +
          "  Mapper<Line, LineR> LINE_R = map(Line.class).to(LineR.class).set(LineR::price).fromService(Prices::price);\n" +
          "  Mapper<Row, RowR> ROW_R = map(Row.class).to(RowR.class)\n" +
          "    .set(RowR::day).from(Row::day, LocalDate::parse)\n" +
          "    .each(RowR::lines, LINE_R);\n" +
          "  Mapper<Line, LineB> LINE_B = map(Line.class).to(LineB.class).set(LineB::getPrice).fromService(Prices::price);\n" +
          "  Mapper<Row, RowB> ROW_B = map(Row.class).to(RowB.class)\n" +
          "    .set(RowB::getDay).from(Row::day, LocalDate::parse)\n" +
          "    .each(RowB::getLines, LINE_B);\n" +
          "  Mapper<Count, Guarded> GUARDED = map(Count.class).to(Guarded.class);\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "ck.Inner",
        "package ck;\n\npublic record Inner(String q, String w) {\n" +
          "  public String w() { if (\"BUG\".equals(w)) throw new IllegalStateException(\"db\"); return w; }\n" +
          "}\n"
      ),
      ProcessorHarness.source("ck.InnerR", "package ck;\n\npublic record InnerR(int q, long w) {}\n"),
      ProcessorHarness.source(
        "ck.Outer",
        "package ck;\n\n" + HEAD + "public record Outer(Inner one, List<Inner> l, Map<String, Inner> m) {}\n"
      ),
      ProcessorHarness.source(
        "ck.OuterR",
        "package ck;\n\n" + HEAD + "public record OuterR(InnerR one, List<InnerR> l, Map<String, InnerR> m) {}\n"
      ),
      ProcessorHarness.source("ck.Sent", "package ck;\n\npublic record Sent(Integer id, String qty, String d) {}\n"),
      ProcessorHarness.source("ck.Held", bean("Held", "Integer", "id", "int", "qty", "LocalDate", "d")),
      ProcessorHarness.source(
        "ck.Sheet",
        "package ck;\n\n" + HEAD + "public record Sheet(String a, List<Sent> l) {}\n"
      ),
      ProcessorHarness.source("ck.Ledger", "package ck;\n\n" + HEAD + "public record Ledger(int a, List<Held> l) {}\n"),
      ProcessorHarness.source("ck.Adr", "package ck;\n\npublic record Adr(String zip, Integer no) {}\n"),
      ProcessorHarness.source("ck.Home", "package ck;\n\npublic record Home(int zip, int no) {}\n"),
      ProcessorHarness.source("ck.Visit", "package ck;\n\npublic record Visit(String day, Adr ad) {}\n"),
      ProcessorHarness.source(
        "ck.Stay",
        "package ck;\n\nimport java.time.LocalDate;\n\npublic record Stay(LocalDate day, Home home) {}\n"
      ),
      ProcessorHarness.source("ck.Ref", "package ck;\n\npublic record Ref(String u) {}\n"),
      ProcessorHarness.source("ck.Named", "package ck;\n\npublic record Named(String n) {}\n"),
      ProcessorHarness.source(
        "ck.Picky",
        "package ck;\n\npublic class Picky {\n" +
          "  public String n(final Ref ref) { throw new IllegalArgumentException(\"db\"); }\n" +
          "}\n"
      ),
      ProcessorHarness.source("ck.Texts", "package ck;\n\npublic record Texts(String u, String k, String d) {}\n"),
      ProcessorHarness.source(
        "ck.Parsed",
        "package ck;\n\n" + HEAD + "public record Parsed(UUID u, Kind k, LocalDate d) {}\n"
      ),
      ProcessorHarness.source("ck.ParsedB", bean("ParsedB", "UUID", "u", "Kind", "k", "LocalDate", "d")),
      ProcessorHarness.source(
        "ck.Folder",
        "package ck;\n\n" + HEAD + "public record Folder(Texts one, List<Texts> many) {}\n"
      ),
      ProcessorHarness.source(
        "ck.FolderR",
        "package ck;\n\n" + HEAD + "public record FolderR(Parsed one, List<Parsed> many) {}\n"
      ),
      ProcessorHarness.source("ck.RefR", "package ck;\n\nimport java.util.UUID;\n\npublic record RefR(UUID u) {}\n"),
      ProcessorHarness.source(
        "ck.Review",
        "package ck;\n\nimport static io.github.eschizoid.telescope.Telescope.apply;\n" +
          HEAD +
          "import java.util.UUID;\n\n" +
          "public interface Review {\n" +
          "  static int n(final String s) {\n" +
          "    if (\"BUG\".equals(s)) throw new IllegalStateException(\"db\");\n" +
          "    return Integer.parseInt(s);\n" +
          "  }\n" +
          "  Mapper<Outer, OuterR> NESTED = map(Outer.class).to(OuterR.class);\n" +
          "  Updater<Sent, Held> HELD = apply(Sent.class).to(Held.class).matching(Held::getId)\n" +
          "    .set(Held::getQty).from(Sent::qty, Review::n).set(Held::getD).from(Sent::d, LocalDate::parse);\n" +
          "  Mapper<Sheet, Ledger> LEDGER = map(Sheet.class).to(Ledger.class).each(Ledger::l, HELD);\n" +
          "  Mapper<Adr, Home> HOME = map(Adr.class).to(Home.class);\n" +
          "  Mapper<Visit, Stay> STAY = map(Visit.class).to(Stay.class)\n" +
          "    .set(Stay::day).from(Visit::day, LocalDate::parse).set(Stay::home).from(v -> HOME.map(v.ad()));\n" +
          "  Mapper<Ref, RefR> REF_STEP = map(Ref.class).to(RefR.class).set(RefR::u).from(Ref::u, UUID::fromString);\n" +
          "  Mapper<Ref, RefR> REF_LAMBDA = map(Ref.class).to(RefR.class).set(RefR::u).from(r -> UUID.fromString(r.u()));\n" +
          "  Mapper<Ref, Named> PICKY = map(Ref.class).to(Named.class).set(Named::n).fromService(Picky::n);\n" +
          "  Mapper<Texts, Parsed> PARSED = map(Texts.class).to(Parsed.class)\n" +
          "    .set(Parsed::u).from(t -> UUID.fromString(t.u())).set(Parsed::k).from(t -> Kind.valueOf(t.k()))\n" +
          "    .set(Parsed::d).from(t -> LocalDate.parse(t.d()));\n" +
          "  Mapper<Texts, ParsedB> PARSED_B = map(Texts.class).to(ParsedB.class)\n" +
          "    .set(ParsedB::getU).from(t -> UUID.fromString(t.u())).set(ParsedB::getK).from(t -> Kind.valueOf(t.k()))\n" +
          "    .set(ParsedB::getD).from(t -> LocalDate.parse(t.d()));\n" +
          "  Mapper<Folder, FolderR> FOLDER = map(Folder.class).to(FolderR.class)\n" +
          "    .set(FolderR::one).from(Folder::one, PARSED).each(FolderR::many, PARSED);\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "ck.ReviewRuns",
        "package ck;\n\n" +
          HEAD +
          "import java.util.logging.*;\nimport java.util.function.Supplier;\n\n" +
          "public final class ReviewRuns {\n" +
          "  private static final Logger REFUSED = Logger.getLogger(\"io.github.eschizoid.telescope.mapper.refused\");\n" +
          "  private static final StringBuilder LOG = new StringBuilder();\n" +
          "  static {\n" +
          "    REFUSED.setLevel(Level.ALL);\n" +
          "    REFUSED.addHandler(new Handler() {\n" +
          "      public void publish(final LogRecord r) {\n" +
          "        if (r.getLevel() == Level.WARNING) LOG.append(\" | WARNING \").append(r.getMessage());\n" +
          "      }\n" +
          "      public void flush() {}\n" +
          "      public void close() {}\n" +
          "    });\n" +
          "  }\n" +
          "  private static String say(final Supplier<?> run) {\n" +
          "    LOG.setLength(0);\n" +
          "    String out;\n" +
          "    try {\n" +
          "      out = String.valueOf(run.get());\n" +
          "    } catch (final RefusedValueException e) {\n" +
          "      final var sb = new StringBuilder(e.problems().toString());\n" +
          "      for (final var kept : e.getSuppressed()) sb.append(\" kept \").append(kept.getMessage());\n" +
          "      out = sb.toString();\n" +
          "    } catch (final RuntimeException e) {\n" +
          "      out = \"threw \" + e.getClass().getSimpleName();\n" +
          "    }\n" +
          "    return out + LOG;\n" +
          "  }\n" +
          "  public static String run() {\n" +
          "    final var bug = new Inner(\"x\", \"BUG\");\n" +
          "    return String.join(\"\\n\",\n" +
          "      say(() -> Review.NESTED.check(new Outer(bug, null, null)).orElseThrow()),\n" +
          "      say(() -> Review.NESTED.check(new Outer(null, List.of(bug), null)).orElseThrow()),\n" +
          "      say(() -> Review.NESTED.check(new Outer(null, List.of(new Inner(\"x\", \"1\"), new Inner(\"1\", \"BUG\")), null)).orElseThrow()),\n" +
          "      say(() -> Review.NESTED.check(new Outer(null, null, Map.of(\"k\", bug))).orElseThrow()),\n" +
          "      say(() -> Review.LEDGER.check(new Sheet(\"z\", List.of(new Sent(null, \"S1\", \"S2\"), new Sent(null, \"1\", \"2026-01-01\")))).orElseThrow()),\n" +
          "      say(() -> Review.LEDGER.check(new Sheet(\"z\", List.of(new Sent(null, \"BUG\", \"2026-01-01\")))).orElseThrow()),\n" +
          "      say(() -> Review.LEDGER.check(new Sheet(\"1\", List.of(new Sent(null, \"BUG\", \"S2\")))).orElseThrow()),\n" +
          "      say(() -> Review.LEDGER.map(new Sheet(\"1\", List.of(new Sent(null, \"1\", \"2026-01-01\")))).l().getFirst().getQty()),\n" +
          "      say(() -> Review.STAY.check(new Visit(\"x\", new Adr(\"1\", null))).orElseThrow()),\n" +
          "      say(() -> Review.STAY.check(new Visit(\"x\", new Adr(\"z\", 1))).orElseThrow()),\n" +
          "      say(() -> Review.REF_STEP.check(new Ref(\"q\")).orElseThrow()),\n" +
          "      say(() -> Review.REF_LAMBDA.check(new Ref(\"q\")).orElseThrow()),\n" +
          "      say(() -> Review.REF_LAMBDA.map(new Ref(\"q\"))),\n" +
          "      say(() -> Review.PICKY.with(new Picky()).check(new Ref(\"q\")).orElseThrow()),\n" +
          "      say(() -> Review.PARSED.check(new Texts(\"q\", \"C\", \"soon\")).orElseThrow()),\n" +
          "      say(() -> Review.PARSED_B.check(new Texts(\"q\", \"C\", \"soon\")).orElseThrow()),\n" +
          "      say(() -> Review.FOLDER.check(new Folder(new Texts(\"q\", \"A\", \"2026-01-01\"),\n" +
          "        List.of(new Texts(UUID.randomUUID().toString(), \"B\", \"2026-01-01\"), new Texts(\"q\", \"C\", \"soon\")))).orElseThrow()));\n" +
          "  }\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "ck.Scenarios",
        "package ck;\n\n" +
          HEAD +
          "public final class Scenarios {\n" +
          "  private static String fields(final Checked<?> checked) {\n" +
          "    return switch (checked) {\n" +
          "      case Checked.Accepted<?> a -> \"accepted\";\n" +
          "      case Checked.Refused<?> r -> r.problems().toString();\n" +
          "    };\n" +
          "  }\n" +
          "  public static String run() {\n" +
          "    final var row = new Row(\"x\", \"C\", \"soon\", List.of(new Line(\"BAG-1\", \"1\"), new Line(\"CUP-2\", \"y\")),\n" +
          "      new LinkedHashSet<>(List.of(\"a\", \"b\")), Map.of(\"eur\", \"z\"), null);\n" +
          "    final var good = new Row(\"3\", \"A\", \"2026-12-28\", List.of(new Line(\"BAG-1\", \"1\")), Set.of(\"7\"),\n" +
          "      Map.of(\"eur\", \"2\"), 4);\n" +
          "    return String.join(\"\\n\",\n" +
          "      fields(M.ROW_R.with(new Prices()).check(row)),\n" +
          "      fields(M.ROW_B.with(new Prices()).check(row)),\n" +
          "      fields(M.ROW_R.with(new Prices()).check(good)),\n" +
          "      fields(M.ROW_B.with(new Prices()).check(good)),\n" +
          "      fields(M.GUARDED.check(new Count(\"12\"))),\n" +
          "      fields(M.GUARDED.check(new Count(\"x\"))));\n" +
          "  }\n" +
          "}\n"
      )
    );
  }

  @Test
  @DisplayName("both paths give the same problems, into a record and into a bean, named by property and place")
  void bothPaths() {
    final var runtime = ApplyColumns.run(columns.runtime, "ck.Scenarios", "run");
    final var generated = ApplyColumns.run(columns.generated, "ck.Scenarios", "run");
    assertEquals(runtime, generated, "the runtime path and the generated code check alike");
    final var lines = runtime.split("\n");
    assertEquals(
      "[count is not a number, kind is not one of A, B, lines[1].quantity is not a number," +
        " lines[1].sku was refused, no product with SKU CUP-2, codes is not a number, codes is not a number," +
        " prices[eur] is not a number, qty is missing, day is not a date]",
      lines[0]
    );
    assertEquals(sorted(lines[0]), sorted(lines[1]), "a bean names the same properties, never an accessor");
    assertEquals("accepted", lines[2]);
    assertEquals("accepted", lines[3]);
    assertEquals("[n was refused, too many]", lines[4], "a constructor's refusal is a refusal of the object it builds");
    assertEquals("[n is not a number]", lines[5], "a refused value never reaches the constructor");
  }

  @Test
  @DisplayName("the review's cases give the same problems, kept failures and warnings on both paths")
  void reviewCases() {
    final var runtime = ApplyColumns.run(columns.runtime, "ck.ReviewRuns", "run");
    final var generated = ApplyColumns.run(columns.generated, "ck.ReviewRuns", "run");
    assertEquals(runtime, generated, "the runtime path and the generated code check alike");
    final var lines = runtime.split("\n");
    assertEquals(
      "[one.q is not a number] kept java.lang.IllegalStateException" +
        " | WARNING a java.lang.IllegalStateException was met after a value was refused at one",
      lines[0],
      "a getter failing in an object whose value was refused is kept and logged with its place"
    );
    assertEquals(
      "[l[0].q is not a number] kept java.lang.IllegalStateException" +
        " | WARNING a java.lang.IllegalStateException was met after a value was refused at l[0]",
      lines[1],
      "the same in a list's element"
    );
    assertEquals(
      "[l[0].q is not a number] kept java.lang.IllegalStateException" +
        " | WARNING a java.lang.IllegalStateException was met after a value was refused at l[1]",
      lines[2],
      "the same in the element after a refused one"
    );
    assertEquals(
      "[m[k].q is not a number] kept java.lang.IllegalStateException" +
        " | WARNING a java.lang.IllegalStateException was met after a value was refused at m[k]",
      lines[3],
      "the same in a map's value"
    );
    assertEquals(
      "[a is not a number, l[0].qty is not a number, l[0].d is not a date]",
      lines[4],
      "a step of an updater an each names refuses text it cannot parse, element by element"
    );
    assertEquals(
      "[a is not a number] kept java.lang.IllegalStateException" +
        " | WARNING a java.lang.IllegalStateException was met after a value was refused at l[0]",
      lines[5],
      "a bug in an updater's step after a refusal is kept and logged with its place"
    );
    assertEquals(
      "[l[0].d is not a date] kept java.lang.IllegalStateException" +
        " | WARNING a java.lang.IllegalStateException was met after a value was refused at l[0]",
      lines[6],
      "a bug the updater's own refusal keeps stays kept by the check's"
    );
    assertEquals("1", lines[7], "map through the same updater is unchanged");
    assertEquals(
      "[day is not a date, ad is missing]",
      lines[8],
      "a mapper a lambda calls is named by what the lambda reads"
    );
    assertEquals("[day is not a date, ad is not a number]", lines[9]);
    assertEquals("[u is not a UUID]", lines[10], "a step's parse is collected");
    assertEquals("[u is not a UUID]", lines[11], "a lambda's IllegalArgumentException is a refused value");
    assertEquals("threw IllegalArgumentException", lines[12], "map is unchanged");
    assertEquals("threw IllegalArgumentException", lines[13], "an object fromService asks has its own failure thrown");
    assertEquals("[u is not a UUID, k is not one of A, B, d is not a date]", lines[14], "lambdas into a record");
    assertEquals(lines[14], lines[15], "lambdas into a bean, named by its properties");
    assertEquals(
      "[one.u is not a UUID, many[1].u is not a UUID, many[1].k is not one of A, B, many[1].d is not a date]",
      lines[16],
      "lambdas nested and in an element"
    );
  }

  private static List<String> sorted(final String problems) {
    return List.of(problems.substring(1, problems.length() - 1).split(", (?=[a-z\\[])")).stream().sorted().toList();
  }
}
