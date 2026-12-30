package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A mapper named after a step converts what the step gives, or each element where it gives several:
 * {@code set(T::lines).from(S::items, LINE)} is {@code each(T::lines, LINE)} whose source property
 * has another name. Each scenario runs both forms on the runtime path and as generated code, and
 * holds the renamed one to what the same {@code each} gives once the property is renamed back: a
 * list with a null element, a null list, a list into a sorted set, a map's values, a bean filled
 * through its adder, a refused value named where it was sent, {@code mapStrict}'s account, a bean
 * the element mapper asks for, and an updater's {@code update} and {@code replace} through {@code
 * matching}.
 */
class RenamedEachTest {

  private static ApplyColumns columns;

  private static final String HEAD = """
    package re;

    import static io.github.eschizoid.telescope.Telescope.apply;
    import static io.github.eschizoid.telescope.Telescope.map;
    import static io.github.eschizoid.telescope.Telescope.mapStrict;

    import io.github.eschizoid.telescope.conversion.*;
    import java.math.BigDecimal;
    import java.util.*;

    """;

  @BeforeAll
  static void compile() {
    columns = new ApplyColumns(
      List.of("-parameters"),
      source("I", "public record I(String sku, Integer quantity, String note) {}"),
      source(
        "L",
        "public record L(String sku, int quantity) implements Comparable<L> {\n" +
          "  public int compareTo(final L other) { return sku.compareTo(other.sku); }\n" +
          "}"
      ),
      source("T", "public record T(String number, List<L> lines, SortedSet<L> sorted, Map<String, L> byKey) {}"),
      source("SameS", "public record SameS(String number, List<I> lines, List<I> sorted, Map<String, I> byKey) {}"),
      source("NewS", "public record NewS(String number, List<I> items, List<I> ranked, Map<String, I> keyed) {}"),
      source(
        "Bag",
        "public class Bag {\n" +
          "  private final List<L> lines = new ArrayList<>();\n" +
          "  public List<L> getLines() { return lines; }\n" +
          "  public void addLine(final L line) { lines.add(new L(line.sku() + \"!\", line.quantity())); }\n" +
          "}"
      ),
      source("BagS", "public record BagS(List<I> lines) {}"),
      source("BagN", "public record BagN(List<I> items) {}"),
      source("O", "public record O(Optional<L> first, List<L> lines) {}"),
      source("ON", "public record ON(Optional<I> maybe, List<I> items) {}"),
      source("P", "public record P(String sku, BigDecimal price) {}"),
      source("PT", "public record PT(List<P> lines) {}"),
      source("PS", "public record PS(List<I> lines) {}"),
      source("PN", "public record PN(List<I> items) {}"),
      source(
        "Prices",
        "public class Prices {\n  public BigDecimal price(final I item) { return BigDecimal.valueOf(item.quantity()); }\n}"
      ),
      source(
        "Line",
        "public class Line {\n" +
          "  private Long id; private String sku; private Integer quantity;\n" +
          "  public Long getId() { return id; } public void setId(final Long v) { id = v; }\n" +
          "  public String getSku() { return sku; } public void setSku(final String v) { sku = v; }\n" +
          "  public Integer getQuantity() { return quantity; } public void setQuantity(final Integer v) { quantity = v; }\n" +
          "  public String toString() { return id + \" \" + sku + \" x\" + quantity; }\n" +
          "}"
      ),
      source(
        "Cart",
        "public class Cart {\n" +
          "  private List<Line> lines = new ArrayList<>();\n" +
          "  public List<Line> getLines() { return lines; } public void setLines(final List<Line> v) { lines = v; }\n" +
          "}"
      ),
      source("Edit", "public record Edit(Long id, String sku, Integer quantity) {}"),
      source("SameC", "public record SameC(List<Edit> lines) {}"),
      source("NewC", "public record NewC(List<Edit> items) {}"),
      source("Label", "public record Label(String sku) {}"),
      source(
        "Over",
        "public class Over {\n" +
          "  private final List<I> items;\n" +
          "  public Over(final List<I> items) { this.items = items; }\n" +
          "  public List<I> getItems() { return items; }\n" +
          "  public List<I> getItems(final String sku) { return items; }\n" +
          "}"
      ),
      source(
        "Base",
        "public class Base<X> {\n" +
          "  private final List<X> items;\n" +
          "  public Base(final List<X> items) { this.items = items; }\n" +
          "  public List<X> getItems() { return items; }\n" +
          "}"
      ),
      source("Sub", "public class Sub extends Base<I> {\n  public Sub(final List<I> items) { super(items); }\n}"),
      source("VL", "public record VL(List<L> lines) {}"),
      source("ES", "public record ES(List<? extends I> lines) {}"),
      source("OneI", "public record OneI(I item) {}"),
      source("WC", "public record WC(List<? extends Edit> items) {}"),
      source(
        "Makers",
        "@SuppressWarnings({\"unchecked\", \"rawtypes\"})\n" +
          "public final class Makers {\n" +
          "  private Makers() {}\n" +
          "  public static final Mapper<I, List<L>> LINES = (Mapper) Mapper.create(\n" +
          "    i -> List.of(new L(i.sku(), i.quantity())), I.class, List.class);\n" +
          "}"
      ),
      source("V", "public record V(List<L> lines, List<Label> labels) {}"),
      source("FS", "public record FS(List<I> lines) {}"),
      source(
        "Pair",
        "public class Pair {\n" +
          "  private List<Line> lines = new ArrayList<>(); private List<Line> copies = new ArrayList<>();\n" +
          "  public List<Line> getLines() { return lines; } public void setLines(final List<Line> v) { lines = v; }\n" +
          "  public List<Line> getCopies() { return copies; } public void setCopies(final List<Line> v) { copies = v; }\n" +
          "}"
      ),
      source(
        "M",
        "public interface M {\n" +
          "  Mapper<I, L> LINE = mapStrict(I.class).to(L.class).ignoring(I::note);\n" +
          "  Mapper<SameS, T> SAME = mapStrict(SameS.class).to(T.class)\n" +
          "    .each(T::lines, LINE).each(T::sorted, LINE).each(T::byKey, LINE);\n" +
          "  Mapper<NewS, T> RENAMED = mapStrict(NewS.class).to(T.class)\n" +
          "    .set(T::number).from(NewS::number)\n" +
          "    .set(T::lines).from(NewS::items, LINE)\n" +
          "    .set(T::sorted).from(NewS::ranked, LINE)\n" +
          "    .set(T::byKey).from(NewS::keyed, LINE);\n" +
          "  Mapper<BagS, Bag> BAG_SAME = map(BagS.class).to(Bag.class).each(Bag::getLines, LINE);\n" +
          "  Mapper<BagN, Bag> BAG_RENAMED = map(BagN.class).to(Bag.class).set(Bag::getLines).from(BagN::items, LINE);\n" +
          "  Mapper<ON, O> OPTIONAL = map(ON.class).to(O.class)\n" +
          "    .set(O::first).from(ON::maybe, LINE)\n" +
          "    .set(O::lines).from(ON::items, LINE).orElse(List.of());\n" +
          "  Mapper<I, P> PRICED = map(I.class).to(P.class).set(P::price).fromService(Prices::price);\n" +
          "  Mapper<PS, PT> PRICED_SAME = map(PS.class).to(PT.class).each(PT::lines, PRICED);\n" +
          "  Mapper<PN, PT> PRICED_RENAMED = map(PN.class).to(PT.class).set(PT::lines).from(PN::items, PRICED);\n" +
          "  Updater<Edit, Line> EDIT = apply(Edit.class).to(Line.class).matching(Line::getId);\n" +
          "  Updater<SameC, Cart> CART_SAME = apply(SameC.class).to(Cart.class).each(Cart::getLines, EDIT);\n" +
          "  Updater<NewC, Cart> CART_RENAMED = apply(NewC.class).to(Cart.class).set(Cart::getLines).from(NewC::items, EDIT);\n" +
          "  Mapper<I, Label> LABEL = map(I.class).to(Label.class);\n" +
          "  Mapper<OneI, VL> STEPPED = map(OneI.class).to(VL.class).set(VL::lines).from(o -> Makers.LINES.map(o.item()));\n" +
          "  Updater<WC, Cart> CART_WILD = apply(WC.class).to(Cart.class).set(Cart::getLines).from(WC::items, EDIT);\n" +
          "  Mapper<ES, VL> EXTENDED = map(ES.class).to(VL.class).each(VL::lines, LINE);\n" +
          "  Mapper<Over, VL> OVERLOADED = map(Over.class).to(VL.class).set(VL::lines).from(Over::getItems, LINE);\n" +
          "  Mapper<Sub, VL> INHERITED = map(Sub.class).to(VL.class).set(VL::lines).from(Sub::getItems, LINE);\n" +
          "  Updater<Edit, Line> UNKEYED = apply(Edit.class).to(Line.class);\n" +
          "  Updater<NewC, Cart> CART_UNKEYED = apply(NewC.class).to(Cart.class).set(Cart::getLines).from(NewC::items, UNKEYED);\n" +
          "  Mapper<FS, V> FAN = map(FS.class).to(V.class)\n" +
          "    .set(V::lines).from(FS::lines, LINE).set(V::labels).from(FS::lines, LABEL);\n" +
          "  Mapper<FS, V> FAN_EACH = map(FS.class).to(V.class)\n" +
          "    .each(V::lines, LINE).set(V::labels).from(FS::lines, LABEL);\n" +
          "  Mapper<FS, V> FAN_EACH_LAST = map(FS.class).to(V.class)\n" +
          "    .set(V::labels).from(FS::lines, LABEL).each(V::lines, LINE);\n" +
          "  Updater<NewC, Pair> PAIR = apply(NewC.class).to(Pair.class)\n" +
          "    .set(Pair::getLines).from(NewC::items, EDIT).set(Pair::getCopies).from(NewC::items, EDIT);\n" +
          "}"
      ),
      source(
        "Probe",
        "public final class Probe {\n" +
          "  static I i(final String sku, final Integer quantity) { return new I(sku, quantity, \"n\"); }\n" +
          "  static String of(final Object made) { return String.valueOf(made); }\n" +
          "  static String failure(final Runnable run) {\n" +
          "    try { run.run(); return \"accepted\"; } catch (final RuntimeException e) { return e.getMessage(); }\n" +
          "  }\n" +
          "  public static String mapped() {\n" +
          "    final var lines = new ArrayList<I>(); lines.add(i(\"a\", 1)); lines.add(null);\n" +
          "    final var sorted = List.of(i(\"c\", 3), i(\"b\", 2));\n" +
          "    final var keyed = Map.of(\"k\", i(\"d\", 4));\n" +
          "    return of(M.SAME.map(new SameS(\"N\", lines, sorted, keyed))) + \" | \"\n" +
          "      + of(M.RENAMED.map(new NewS(\"N\", lines, sorted, keyed)));\n" +
          "  }\n" +
          "  public static String nulls() {\n" +
          "    return of(M.SAME.map(new SameS(\"N\", null, null, null))) + \" | \"\n" +
          "      + of(M.RENAMED.map(new NewS(\"N\", null, null, null)));\n" +
          "  }\n" +
          "  public static String containerClasses() {\n" +
          "    final var lines = List.of(i(\"a\", 1));\n" +
          "    final var same = M.SAME.map(new SameS(\"N\", lines, lines, Map.of()));\n" +
          "    final var renamed = M.RENAMED.map(new NewS(\"N\", lines, lines, Map.of()));\n" +
          "    return same.lines().getClass().getSimpleName() + \" \" + same.sorted().getClass().getSimpleName() + \" | \"\n" +
          "      + renamed.lines().getClass().getSimpleName() + \" \" + renamed.sorted().getClass().getSimpleName();\n" +
          "  }\n" +
          "  public static String refused() {\n" +
          "    final var lines = new ArrayList<I>(); lines.add(i(\"a\", 1)); lines.add(i(\"b\", null));\n" +
          "    return failure(() -> M.SAME.map(new SameS(\"N\", lines, List.of(), Map.of()))) + \" | \"\n" +
          "      + failure(() -> M.RENAMED.map(new NewS(\"N\", lines, List.of(), Map.of())));\n" +
          "  }\n" +
          "  public static String checked() {\n" +
          "    final var lines = new ArrayList<I>(); lines.add(i(\"a\", 1)); lines.add(i(\"b\", null));\n" +
          "    return M.SAME.check(new SameS(\"N\", lines, List.of(), Map.of())) + \" | \"\n" +
          "      + M.RENAMED.check(new NewS(\"N\", lines, List.of(), Map.of()));\n" +
          "  }\n" +
          "  public static String adder() {\n" +
          "    final var lines = List.of(i(\"a\", 1), i(\"b\", 2));\n" +
          "    return of(M.BAG_SAME.map(new BagS(lines)).getLines()) + \" | \"\n" +
          "      + of(M.BAG_RENAMED.map(new BagN(lines)).getLines());\n" +
          "  }\n" +
          "  public static String optional() {\n" +
          "    return of(M.OPTIONAL.map(new ON(Optional.of(i(\"a\", 1)), null))) + \" \"\n" +
          "      + of(M.OPTIONAL.map(new ON(Optional.empty(), List.of(i(\"b\", 2)))));\n" +
          "  }\n" +
          "  public static String served() {\n" +
          "    final var lines = List.of(i(\"a\", 1), i(\"b\", 2));\n" +
          "    return of(M.PRICED_SAME.with(new Prices()).map(new PS(lines))) + \" | \"\n" +
          "      + of(M.PRICED_RENAMED.with(new Prices()).map(new PN(lines))) + \" | \"\n" +
          "      + failure(() -> M.PRICED_RENAMED.map(new PN(lines))).lines().findFirst().orElse(\"\");\n" +
          "  }\n" +
          "  public static String explained() {\n" +
          "    return M.RENAMED.explain().toString();\n" +
          "  }\n" +
          "  static Cart cart() {\n" +
          "    final var cart = new Cart();\n" +
          "    for (long id = 1; id <= 3; id++) {\n" +
          "      final var line = new Line(); line.setId(id); line.setSku(\"s\" + id); line.setQuantity((int) id);\n" +
          "      cart.getLines().add(line);\n" +
          "    }\n" +
          "    return cart;\n" +
          "  }\n" +
          "  public static String updated() {\n" +
          "    final var edits = List.of(new Edit(2L, null, 9), new Edit(null, \"h\", 1));\n" +
          "    return of(M.CART_SAME.update(cart(), new SameC(edits)).getLines()) + \" \"\n" +
          "      + of(M.CART_SAME.replace(cart(), new SameC(edits)).getLines()) + \" | \"\n" +
          "      + of(M.CART_RENAMED.update(cart(), new NewC(edits)).getLines()) + \" \"\n" +
          "      + of(M.CART_RENAMED.replace(cart(), new NewC(edits)).getLines());\n" +
          "  }\n" +
          "  public static String stepped() {\n" +
          "    return of(M.STEPPED.map(new OneI(i(\"a\", 1)))) + \" \" + of(M.STEPPED.map(new OneI(null)));\n" +
          "  }\n" +
          "  public static String wild() {\n" +
          "    final var edits = List.of(new Edit(2L, null, 9), new Edit(null, \"h\", 1));\n" +
          "    return of(M.CART_WILD.update(cart(), new WC(edits)).getLines());\n" +
          "  }\n" +
          "  public static String extended() {\n" +
          "    return of(M.EXTENDED.map(new ES(List.of(i(\"a\", 1)))));\n" +
          "  }\n" +
          "  public static String getters() {\n" +
          "    final var lines = List.of(i(\"a\", 1));\n" +
          "    return of(M.OVERLOADED.map(new Over(lines))) + \" \" + of(M.INHERITED.map(new Sub(lines)));\n" +
          "  }\n" +
          "  public static String unkeyed() {\n" +
          "    return failure(() -> M.CART_UNKEYED.update(cart(), new NewC(List.of(new Edit(2L, null, 9)))));\n" +
          "  }\n" +
          "  public static String fanned() {\n" +
          "    final var lines = List.of(i(\"a\", 1), i(\"b\", 2));\n" +
          "    final var refused = new ArrayList<I>(); refused.add(i(\"a\", 1)); refused.add(i(\"b\", null));\n" +
          "    return of(M.FAN.map(new FS(lines))) + \" \" + of(M.FAN_EACH.map(new FS(lines))) + \" \"\n" +
          "      + of(M.FAN_EACH_LAST.map(new FS(lines))) + \" \" + of(M.FAN.map(new FS(null))) + \" \"\n" +
          "      + failure(() -> M.FAN.map(new FS(refused))) + \" \" + failure(() -> M.FAN_EACH_LAST.map(new FS(refused)));\n" +
          "  }\n" +
          "  public static String fannedApply() {\n" +
          "    final var pair = new Pair();\n" +
          "    for (long id = 1; id <= 2; id++) {\n" +
          "      final var line = new Line(); line.setId(id); line.setSku(\"s\" + id); line.setQuantity((int) id);\n" +
          "      pair.getLines().add(line);\n" +
          "      final var copy = new Line(); copy.setId(id); copy.setSku(\"c\" + id); copy.setQuantity((int) id);\n" +
          "      pair.getCopies().add(copy);\n" +
          "    }\n" +
          "    M.PAIR.update(pair, new NewC(List.of(new Edit(2L, null, 9), new Edit(null, \"h\", 1))));\n" +
          "    return pair.getLines() + \" \" + pair.getCopies();\n" +
          "  }\n" +
          "  public static String unknownKey() {\n" +
          "    final var edits = List.of(new Edit(2L, null, 9), new Edit(7L, null, 1));\n" +
          "    final var held = cart();\n" +
          "    return failure(() -> M.CART_SAME.update(cart(), new SameC(edits))) + \" | \"\n" +
          "      + failure(() -> M.CART_RENAMED.update(held, new NewC(edits))) + \" | \" + held.getLines();\n" +
          "  }\n" +
          "}"
      )
    );
  }

  private static JavaFileObject source(final String name, final String body) {
    return ProcessorHarness.source("re." + name, HEAD + body + "\n");
  }

  /**
   * What {@code probe} answers on both paths, each the same {@code each} and then the renamed one,
   * held to one answer on both paths, the renamed one's names written as the same one's.
   */
  private static String sameOnBoth(final String probe, final String... renames) {
    final var runtime = ApplyColumns.run(columns.runtime, "re.Probe", probe);
    final var generated = ApplyColumns.run(columns.generated, "re.Probe", probe);
    assertEquals(runtime, generated, probe + " gives one answer on both paths");
    final var halves = runtime.split(" \\| ", -1);
    var renamed = halves[1];
    for (var i = 0; i < renames.length; i += 2) renamed = renamed.replace(renames[i], renames[i + 1]);
    // Each half is led by the name of its own mapper.
    renamed = renamed.replace("RENAMED could not ", "SAME could not ");
    assertEquals(halves[0], renamed, probe + ": the renamed each gives what the same each gives");
    return runtime;
  }

  @Test
  @DisplayName("a list with a null element, a list into a sorted set and a map's values convert as each converts them")
  void listsSortedSetsAndMaps() {
    final var answer = sameOnBoth("mapped");
    assertEquals(
      "T[number=N, lines=[L[sku=a, quantity=1], null], sorted=[L[sku=b, quantity=2], L[sku=c, quantity=3]]," +
        " byKey={k=L[sku=d, quantity=4]}]",
      answer.split(" \\| ")[0]
    );
  }

  @Test
  @DisplayName("null collections give null, as each gives")
  void nullCollections() {
    assertEquals("T[number=N, lines=null, sorted=null, byKey=null]", sameOnBoth("nulls").split(" \\| ")[0]);
  }

  @Test
  @DisplayName("the container built is the class each builds, a sorted set for a SortedSet")
  void theContainerBuilt() {
    assertEquals("ArrayList TreeSet", sameOnBoth("containerClasses").split(" \\| ")[0]);
  }

  @Test
  @DisplayName("a null for a primitive is refused naming the place in what was sent, items[1].quantity")
  void aRefusalNamesThePlaceSent() {
    final var answer = sameOnBoth("refused", "items[", "lines[", "M.RENAMED", "M.SAME");
    assertTrue(answer.split(" \\| ")[1].contains(": items[1].quantity is missing"), answer);
  }

  @Test
  @DisplayName("check names each refused value at its place in what was sent")
  void checkNamesThePlaceSent() {
    final var answer = sameOnBoth("checked", "items[", "lines[");
    assertTrue(answer.split(" \\| ")[1].contains("items[1].quantity"), answer);
  }

  @Test
  @DisplayName("a bean whose collection has no setter is filled through its adder, as each fills it")
  void theAdderFillsTheBean() {
    assertEquals("[L[sku=a!, quantity=1], L[sku=b!, quantity=2]]", sameOnBoth("adder").split(" \\| ")[0]);
  }

  @Test
  @DisplayName("an Optional's value converts through the mapper, and an orElse fills a null list")
  void optionalAndOrElse() {
    final var runtime = ApplyColumns.run(columns.runtime, "re.Probe", "optional");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "re.Probe", "optional"));
    assertEquals(
      "O[first=Optional[L[sku=a, quantity=1]], lines=[]] O[first=Optional.empty, lines=[L[sku=b, quantity=2]]]",
      runtime
    );
  }

  @Test
  @DisplayName("the beans the element mapper asks for come along, bound by with and refused unbound")
  void servicesComeAlong() {
    final var answer = sameOnBoth("served");
    final var parts = answer.split(" \\| ");
    assertEquals("PT[lines=[P[sku=a, price=1], P[sku=b, price=2]]]", parts[0]);
    assertTrue(parts[2].startsWith("M.PRICED"), answer);
  }

  @Test
  @DisplayName("explain() says where each element comes from and the mapper converting it, alike on both paths")
  void explainShowsTheElementMapper() {
    final var runtime = ApplyColumns.run(columns.runtime, "re.Probe", "explained");
    final var generated = ApplyColumns.run(columns.generated, "re.Probe", "explained");
    // The line saying how the mapper runs is the one the paths differ in.
    assertEquals(
      runtime
        .lines()
        .filter(line -> !line.contains("RUNS AS"))
        .toList(),
      generated
        .lines()
        .filter(line -> !line.contains("RUNS AS"))
        .toList()
    );
    assertTrue(runtime.lines().anyMatch(line -> line.matches(" *lines +NewS\\.items, by LINE")), runtime);
  }

  @Test
  @DisplayName("an updater named after a step updates and replaces matched elements as each does")
  void anUpdaterChangesEachElement() {
    assertEquals(
      "[1 s1 x1, 2 s2 x9, 3 s3 x3, null h x1] [2 null x9, null h x1]",
      sameOnBoth("updated").split(" \\| ")[0]
    );
  }

  @Test
  @DisplayName("a key no held element has is refused naming the place sent, and nothing is written")
  void anUnknownKeyIsRefusedAtThePlaceSent() {
    final var answer = sameOnBoth("unknownKey", "items[", "lines[");
    final var parts = answer.split(" \\| ");
    assertTrue(parts[1].contains(": items[1].id is "), answer);
    assertEquals("[1 s1 x1, 2 s2 x2, 3 s3 x3]", parts[2]);
  }

  @Test
  @DisplayName("one source list fills two targets through two mappers, by from or by each beside it, in either order")
  void oneSourceListFillsTwoTargets() {
    final var runtime = ApplyColumns.run(columns.runtime, "re.Probe", "fanned");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "re.Probe", "fanned"));
    final var both = "V[lines=[L[sku=a, quantity=1], L[sku=b, quantity=2]], labels=[Label[sku=a], Label[sku=b]]]";
    final var refused =
      " could not make a V: lines[1].quantity is missing\n\n" +
      "    check(value), in place of map(value), gives every problem at once, each with its place";
    assertEquals(
      String.join(" ", both, both, both, "V[lines=null, labels=null]", "M.FAN" + refused, "M.FAN_EACH_LAST" + refused),
      runtime
    );
  }

  @Test
  @DisplayName("one sent list changes two held collections through two updaters, each as its own each would")
  void oneSentListChangesTwoCollections() {
    final var runtime = ApplyColumns.run(columns.runtime, "re.Probe", "fannedApply");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "re.Probe", "fannedApply"));
    assertEquals("[1 s1 x1, 2 s2 x9, null h x1] [1 c1 x1, 2 c2 x9, null h x1]", runtime);
  }

  @Test
  @DisplayName("a step may name an overloaded getter, a getter a generic superclass declares, or a record accessor")
  void stepsJavaInfersWithOneSignature() {
    final var runtime = ApplyColumns.run(columns.runtime, "re.Probe", "getters");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "re.Probe", "getters"));
    assertEquals("VL[lines=[L[sku=a, quantity=1]]] VL[lines=[L[sku=a, quantity=1]]]", runtime);
  }

  @Test
  @DisplayName("a mapper making a whole container is called in a lambda, which Java checks, a null included")
  void aMapperOfAWholeContainerIsCalledInALambda() {
    final var runtime = ApplyColumns.run(columns.runtime, "re.Probe", "stepped");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "re.Probe", "stepped"));
    assertEquals("VL[lines=[L[sku=a, quantity=1]]] VL[lines=null]", runtime);
  }

  @Test
  @DisplayName("a mapper making a whole container is refused by name, proposing the lambda Java checks")
  void aMapperOfAWholeContainerIsRefused() throws ReflectiveOperationException {
    final var owed =
      "W.WRONG cannot check T.lines: a mapper of List to List cannot say that it gives a List<L>\n" +
      "\n" +
      "    T.lines  List<L>\n" +
      "\n" +
      "    Write  .set(T::lines).from(s -> ….map(s.items()))  a lambda, which Java checks against the List<L>";
    assertEquals(
      List.of(owed, owed),
      refusals(
        "rwh",
        "  @SuppressWarnings({\"unchecked\", \"rawtypes\"}) Mapper<java.util.List<I>, java.util.List<L>> WHOLE =\n" +
          "    (Mapper) Mapper.create(l -> l, java.util.List.class, java.util.List.class);\n" +
          "  Mapper<S, T> WRONG = map(S.class).to(T.class).set(T::lines).from(S::items, WHOLE);\n"
      )
    );
  }

  @Test
  @DisplayName("an updater named after a step takes a sent list of a wildcard extending its class, as map does")
  void anUpdaterTakesAWildcardList() {
    final var runtime = ApplyColumns.run(columns.runtime, "re.Probe", "wild");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "re.Probe", "wild"));
    assertEquals("[1 s1 x1, 2 s2 x9, 3 s3 x3, null h x1]", runtime);
  }

  @Test
  @DisplayName("an updater of a subclass named for a property held as its superclass is refused, naming both")
  void anUpdaterOfASubclassIsRefused() throws ReflectiveOperationException {
    final var refused = holderRefusal(
      "resub",
      "public class Part { private String name; public Part() {}" +
        " public String getName() { return name; } public void setName(final String v) { name = v; } }",
      "public class SubPart extends Part { public SubPart() {} }",
      "Part",
      "Updater<PartEdit, SubPart> SUB = apply(PartEdit.class).to(SubPart.class);"
    );
    assertTrue(refused.contains("cannot change Part through") && refused.contains("it changes SubPart from"), refused);
  }

  @Test
  @DisplayName("a raw updater of a generic class named for a property giving it type arguments is refused, saying why")
  void aRawUpdaterOfAGenericClassIsRefused() throws ReflectiveOperationException {
    final var refused = holderRefusal(
      "reraw",
      "public class Part<T> { private String name; public Part() {}" +
        " public String getName() { return name; } public void setName(final String v) { name = v; } }",
      "public class SubPart { public SubPart() {} }",
      "Part<Integer>",
      "@SuppressWarnings(\"rawtypes\") Updater<PartEdit, Part> SUB = apply(PartEdit.class).to(Part.class);"
    );
    assertTrue(
      refused.contains("is an Updater of Part without <…>, and Holder.part is a Part<Integer>") &&
        refused.contains("for Holder.part"),
      refused
    );
  }

  /**
   * The first two lines of the refusal, alike on both paths, of an updater changing a {@code
   * Holder}'s {@code part}, held as {@code held}, through {@code updater}, named {@code SUB}.
   */
  @SuppressWarnings("unchecked")
  private static String holderRefusal(
    final String name,
    final String part,
    final String subPart,
    final String held,
    final String updater
  ) throws ReflectiveOperationException {
    final var files = new String[] {
      "$.Part",
      part,
      "$.SubPart",
      subPart,
      "$.Holder",
      "public class Holder { private " +
      held +
      " part; public Holder() {}" +
      " public " +
      held +
      " getPart() { return part; } public void setPart(final " +
      held +
      " v) { part = v; } }",
      "$.PartEdit",
      "public record PartEdit(String name) {}",
      "$.HolderEdit",
      "public record HolderEdit(PartEdit part) {}",
      "$.W",
      "import static io.github.eschizoid.telescope.Telescope.apply;\n" +
      "import io.github.eschizoid.telescope.conversion.Updater;\n" +
      "public interface W {\n  " +
      updater +
      "\n  Updater<HolderEdit, Holder> WRONG = apply(HolderEdit.class).to(Holder.class)\n" +
      "    .set(Holder::getPart).from(HolderEdit::part, SUB);\n" +
      "}\n",
    };
    final var q = CrossPathCorpusTest.PACKAGE + "." + name;
    final var processed = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      CrossPathCorpusTest.sourcesOf(q, files)
    );
    assertFalse(processed.success(), "the processor refuses the updater");
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), CrossPathCorpusTest.sourcesOf(q, files));
    assertTrue(plain.success(), plain::errorMessages);
    final var classes = CrossPathCorpusTest.loadedApart(plain);
    final var wrong = (Updater<Object, Object>) classes.get(q + ".W").getField("WRONG").get(null);
    String thrown;
    try {
      wrong.update(
        classes.get(q + ".Holder").getConstructor().newInstance(),
        classes
          .get(q + ".HolderEdit")
          .getConstructors()[0].newInstance(classes.get(q + ".PartEdit").getConstructors()[0].newInstance("a"))
      );
      thrown = "accepted";
    } catch (final IllegalStateException refused) {
      thrown = refused.getMessage();
    }
    final var compiled = firstTwo(processed.errors().getFirst().getMessage(Locale.ROOT));
    assertEquals(compiled, firstTwo(thrown));
    return compiled;
  }

  @Test
  @DisplayName("each converts a list of a wildcard extending the mapper's class, its elements of that class")
  void eachConvertsAWildcardList() {
    final var runtime = ApplyColumns.run(columns.runtime, "re.Probe", "extended");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "re.Probe", "extended"));
    assertEquals("VL[lines=[L[sku=a, quantity=1]]]", runtime);
  }

  @Test
  @DisplayName("an update through an updater with no matching is refused naming the collection it writes")
  void anUnkeyedUpdaterIsRefusedNamingTheWordWritten() {
    final var runtime = ApplyColumns.run(columns.runtime, "re.Probe", "unkeyed");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "re.Probe", "unkeyed"));
    assertTrue(runtime.contains("cannot update Cart.lines: M.UNKEYED has no matching(...)"), runtime);
  }

  @Test
  @DisplayName("a mapper taking another element than the step gives is refused by name, on both paths alike")
  void aMapperTakingAnotherElementIsRefusedByName() throws ReflectiveOperationException {
    final var owed =
      "W.WRONG cannot convert items: the mapper from names takes Other, and S.items is a List<I>\n" +
      "\n" +
      "    S.items  List<I>\n" +
      "\n" +
      "    Write  .from(…, …)  a mapper that takes what S.items holds";
    assertEquals(
      List.of(owed, owed),
      refusals(
        "ret",
        "  Mapper<Other, L> OTHER = map(Other.class).to(L.class);\n" +
          "  Mapper<S, T> WRONG = map(S.class).to(T.class).set(T::lines).from(S::items, OTHER);\n"
      )
    );
  }

  @Test
  @DisplayName("a raw list read through a mapper of an element is refused by name, on both paths alike")
  void aRawListIsRefusedByName() throws ReflectiveOperationException {
    final var owed =
      "W.WRONG cannot use the mapper in from(...) for items: it takes an I, and R.items is a List\n" +
      "\n" +
      "    R.items  List\n" +
      "\n" +
      "    Write  .from(…, …)  a mapper that takes a List";
    assertEquals(
      List.of(owed, owed),
      refusals(
        "rer",
        "  Mapper<I, L> LINE = map(I.class).to(L.class);\n" +
          "  Mapper<R, T> WRONG = map(R.class).to(T.class).set(T::lines).from(R::items, LINE);\n",
        "R"
      )
    );
  }

  @Test
  @DisplayName("a mapper making another element class is refused by name, on both paths in the same words")
  void aMapperOfAnotherElementIsRefusedByName() throws ReflectiveOperationException {
    final var owed =
      "W.WRONG cannot convert lines: the mapper from names makes Other, and T.lines is a List<L>\n" +
      "\n" +
      "    T.lines  List<L>\n" +
      "\n" +
      "    Write  .from(…, …)  a mapper that makes what T.lines holds";
    assertEquals(
      List.of(owed, owed),
      refusals(
        "rew",
        "  Mapper<I, Other> OTHER = map(I.class).to(Other.class);\n" +
          "  Mapper<S, T> WRONG = map(S.class).to(T.class).set(T::lines).from(S::items, OTHER);\n"
      )
    );
  }

  @Test
  @DisplayName("a list of objects read under another name with no mapper is refused, proposing one named after it")
  void aRenamedListWithNoMapperProposesOne() throws ReflectiveOperationException {
    final var owed =
      "W.WRONG cannot fill lines: S::items gives a List<I>, and lines is a List<L>\n" +
      "\n" +
      "    .set(T::lines).from(S::items)\n" +
      "\n" +
      "    Write  .set(T::lines).from(S::items, …)  a mapper of I to L, for each element";
    assertEquals(
      List.of(owed, owed),
      refusals("ren", "  Mapper<S, T> WRONG = map(S.class).to(T.class).set(T::lines).from(S::items);\n")
    );
  }

  @Test
  @DisplayName("an Optional read into a property holding one value is refused as such, and the lambda it offers maps")
  void anOptionalIntoOneValueIsRefusedWithALambdaThatMaps() throws ReflectiveOperationException {
    final var owed =
      "W.WRONG cannot fill line: G.gift is an Optional<I>, and line holds one L\n" +
      "\n" +
      "    G.gift  Optional<I>\n" +
      "    U.line  L\n" +
      "\n" +
      "    Write  .set(U::line).from(s -> s.gift().map(…::map).orElse(null))  the mapper of the value, null where it is empty\n" +
      "    or     Optional<L> line                                            in U";
    final var line = "  Mapper<I, L> LINE = map(I.class).to(L.class);\n";
    assertEquals(
      List.of(owed, owed),
      refusals("reo", line + "  Mapper<G, U> WRONG = map(G.class).to(U.class).set(U::line).from(G::gift, LINE);\n", "G")
    );
    final var lambda = "s -> s.gift().map(LINE::map).orElse(null)";
    final var fixed =
      "  Mapper<G, U> FIXED = map(G.class).to(U.class).set(U::line).from(" +
      lambda +
      ");\n" +
      "  static String run() {\n" +
      "    return FIXED.map(new G(java.util.Optional.of(new I(\"a\")))) + \" \" +" +
      " FIXED.map(new G(java.util.Optional.empty()));\n" +
      "  }\n";
    final var q = CrossPathCorpusTest.PACKAGE + ".reof";
    final var sources = CrossPathCorpusTest.sourcesOf(q, files(line + fixed));
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), sources);
    assertTrue(processed.success(), processed::errorMessages);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertTrue(plain.success(), plain::errorMessages);
    final var owedMapped = "U[line=L[sku=a]] U[line=null]";
    assertEquals(owedMapped, ApplyColumns.run(ApplyColumns.loader(processed), q + ".W", "run"));
    assertEquals(owedMapped, ApplyColumns.run(ApplyColumns.loader(plain), q + ".W", "run"));
  }

  /**
   * The refusal of the field {@code WRONG} declared among {@code fields}, as the processor reports
   * it, without the indent javac adds to each line after the first, and as the runtime path throws
   * it.
   */
  private static List<String> refusals(final String name, final String fields) throws ReflectiveOperationException {
    return refusals(name, fields, "S");
  }

  /**
   * As {@link #refusals(String, String)}, the mapper run on an instance of {@code input}, {@code S}
   * or {@code R}, a record of a raw list.
   */
  private static List<String> refusals(final String name, final String fields, final String input)
    throws ReflectiveOperationException {
    final var files = files(fields);
    final var q = CrossPathCorpusTest.PACKAGE + "." + name;
    final var processed = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      CrossPathCorpusTest.sourcesOf(q, files)
    );
    assertFalse(processed.success(), "the processor refuses the mapper");
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), CrossPathCorpusTest.sourcesOf(q, files));
    assertTrue(plain.success(), plain::errorMessages);
    final var classes = CrossPathCorpusTest.loadedApart(plain);
    return List.of(
      processed.errors().getFirst().getMessage(Locale.ROOT).replace("\n  ", "\n"),
      thrown(classes, q, input)
    );
  }

  /**
   * The classes the refusals are read over, and the interface {@code W} declaring {@code fields}.
   */
  private static String[] files(final String fields) {
    return new String[] {
      "$.R",
      "@SuppressWarnings(\"rawtypes\") public record R(java.util.List items) {}",
      "$.G",
      "public record G(java.util.Optional<I> gift) {}",
      "$.U",
      "public record U(L line) {}",
      "$.I",
      "public record I(String sku) {}",
      "$.Other",
      "public record Other(String sku) {}",
      "$.L",
      "public record L(String sku) {}",
      "$.S",
      "public record S(java.util.List<I> items) {}",
      "$.T",
      "public record T(java.util.List<L> lines) {}",
      "$.W",
      "import static io.github.eschizoid.telescope.Telescope.map;\n" +
      "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
      "public interface W {\n" +
      fields +
      "}\n",
    };
  }

  private static String firstTwo(final String message) {
    // The processor's diagnostic indents its second line further than the exception's message.
    return String.join("\n", message.lines().limit(2).map(String::strip).toList());
  }

  @SuppressWarnings("unchecked")
  private static String thrown(final Map<String, Class<?>> classes, final String q, final String input)
    throws ReflectiveOperationException {
    final var mapper = (Mapper<Object, Object>) classes.get(q + ".W").getField("WRONG").get(null);
    try {
      final var constructor = classes.get(q + "." + input).getConstructors()[0];
      final var empty = constructor.getParameterTypes()[0] == Optional.class ? Optional.empty() : List.of();
      mapper.map(constructor.newInstance(empty));
      return "accepted";
    } catch (final IllegalStateException refused) {
      return refused.getMessage();
    }
  }
}
