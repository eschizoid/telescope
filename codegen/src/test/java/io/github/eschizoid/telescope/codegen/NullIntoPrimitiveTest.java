package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A null a primitive would have to take is refused by {@code map(...).to(...)} on both paths, with
 * an {@code IllegalArgumentException} naming where it was read: by name for all eight primitives,
 * through a renamed property, steps, a lambda, a bean, an empty {@code Optional} and a text, into a
 * record, a bean built through its setters, its builder or its constructor, and below the mapper's
 * own pair in an object, a list, a set and a map. An {@code orElse} gives its value, and {@code
 * to(null)} writes the default on purpose.
 */
class NullIntoPrimitiveTest {

  private static ApplyColumns columns;

  private static final String HEAD =
    "import static io.github.eschizoid.telescope.Telescope.map;\n" +
    "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
    "import java.util.*;\n\n";

  @BeforeAll
  static void compile() {
    columns = new ApplyColumns(
      List.of("-parameters"),
      ProcessorHarness.source(
        "np.Boxes",
        "package np;\n\npublic record Boxes(Boolean z, Byte b, Short s, Integer i, Long l, Float f, Double d, Character c) {}\n"
      ),
      ProcessorHarness.source(
        "np.Prims",
        "package np;\n\npublic record Prims(boolean z, byte b, short s, int i, long l, float f, double d, char c) {}\n"
      ),
      ProcessorHarness.source(
        "np.Renamed",
        "package np;\n\n" +
          "public record Renamed(boolean z2, byte b2, short s2, int i2, long l2, float f2, double d2, char c2) {}\n"
      ),
      ProcessorHarness.source("np.Inner", "package np;\n\npublic record Inner(Integer n) {}\n"),
      ProcessorHarness.source(
        "np.Box",
        "package np;\n\nimport java.util.Optional;\n\n" +
          "public record Box(Integer qty, Inner inner, Optional<String> opt, String text, Integer big) {}\n"
      ),
      ProcessorHarness.source("np.One", "package np;\n\npublic record One(int n) {}\n"),
      ProcessorHarness.source("np.Wide", "package np;\n\npublic record Wide(long big) {}\n"),
      ProcessorHarness.source(
        "np.Opt",
        "package np;\n\nimport java.util.Optional;\n\npublic record Opt(Optional<String> n) {}\n"
      ),
      ProcessorHarness.source("np.Text", "package np;\n\npublic record Text(String n) {}\n"),
      ProcessorHarness.source(
        "np.Counter",
        "package np;\n\npublic class Counter {\n  public Integer count(final Box box) { return box.qty(); }\n}\n"
      ),
      ProcessorHarness.source("np.Line", "package np;\n\npublic record Line(String sku, Integer quantity) {}\n"),
      ProcessorHarness.source("np.Item", "package np;\n\npublic record Item(String sku, int quantity) {}\n"),
      ProcessorHarness.source(
        "np.ItemBean",
        "package np;\n\npublic class ItemBean {\n" +
          "  private String sku;\n  private int quantity = 99;\n" +
          "  public String getSku() { return sku; }\n  public void setSku(final String sku) { this.sku = sku; }\n" +
          "  public int getQuantity() { return quantity; }\n" +
          "  public void setQuantity(final int quantity) { this.quantity = quantity; }\n" +
          "  @Override public String toString() { return sku + \"x\" + quantity; }\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "np.ItemBuilt",
        "package np;\n\npublic final class ItemBuilt {\n" +
          "  private final String sku;\n  private final int quantity;\n" +
          "  private ItemBuilt(final String sku, final int quantity) { this.sku = sku; this.quantity = quantity; }\n" +
          "  public String getSku() { return sku; }\n  public int getQuantity() { return quantity; }\n" +
          "  public static Builder builder() { return new Builder(); }\n" +
          "  public static final class Builder {\n" +
          "    private String sku;\n    private int quantity = 99;\n" +
          "    public Builder sku(final String sku) { this.sku = sku; return this; }\n" +
          "    public Builder quantity(final int quantity) { this.quantity = quantity; return this; }\n" +
          "    public ItemBuilt build() { return new ItemBuilt(sku, quantity); }\n" +
          "  }\n" +
          "  @Override public String toString() { return sku + \"x\" + quantity; }\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "np.ItemMade",
        "package np;\n\npublic final class ItemMade {\n" +
          "  private final String sku;\n  private final int quantity;\n" +
          "  public ItemMade(final String sku, final int quantity) { this.sku = sku; this.quantity = quantity; }\n" +
          "  public String getSku() { return sku; }\n  public int getQuantity() { return quantity; }\n" +
          "  @Override public String toString() { return sku + \"x\" + quantity; }\n" +
          "}\n"
      ),
      ProcessorHarness.source("np.Flag", "package np;\n\npublic record Flag(Boolean on, Integer n, Integer m) {}\n"),
      ProcessorHarness.source(
        "np.OnBean",
        "package np;\n\npublic class OnBean {\n" +
          "  private boolean on = true;\n" +
          "  public Boolean getOn() { return on; }\n  public void setOn(final boolean on) { this.on = on; }\n" +
          "  @Override public String toString() { return \"on=\" + on; }\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "np.BoxedMade",
        "package np;\n\npublic final class BoxedMade {\n" +
          "  private final Integer n;\n" +
          "  public BoxedMade(final int n) { this.n = n; }\n  public Integer getN() { return n; }\n" +
          "  @Override public String toString() { return \"n=\" + n; }\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "np.Cart",
        "package np;\n\nimport java.util.*;\n\n" +
          "public record Cart(Line one, List<Line> lines, Set<Line> set, Map<String, Line> byKey) {}\n"
      ),
      ProcessorHarness.source(
        "np.CartView",
        "package np;\n\nimport java.util.*;\n\n" +
          "public record CartView(Item one, List<Item> lines, Set<Item> set, Map<String, Item> byKey) {}\n"
      ),
      ProcessorHarness.source(
        "np.Mappers",
        "package np;\n\n" +
          HEAD +
          "public interface Mappers {\n" +
          "  Mapper<Boxes, Prims> BY_NAME = map(Boxes.class).to(Prims.class);\n" +
          "  Mapper<Boxes, Renamed> RENAMED = map(Boxes.class).to(Renamed.class)\n" +
          "    .set(Renamed::z2).from(Boxes::z).set(Renamed::b2).from(Boxes::b).set(Renamed::s2).from(Boxes::s)\n" +
          "    .set(Renamed::i2).from(Boxes::i).set(Renamed::l2).from(Boxes::l).set(Renamed::f2).from(Boxes::f)\n" +
          "    .set(Renamed::d2).from(Boxes::d).set(Renamed::c2).from(Boxes::c);\n" +
          "  Mapper<Box, One> FROM = map(Box.class).to(One.class).set(One::n).from(Box::qty);\n" +
          "  Mapper<Box, One> STEPS = map(Box.class).to(One.class).set(One::n).from(Box::inner, Inner::n);\n" +
          "  Mapper<Box, One> LAMBDA = map(Box.class).to(One.class).set(One::n).from(b -> b.qty());\n" +
          "  Mapper<Box, One> USING = map(Box.class).to(One.class).set(One::n).fromService(Counter::count);\n" +
          "  Mapper<Box, One> RENAMED_OPT = map(Box.class).to(One.class).set(One::n).from(Box::opt);\n" +
          "  Mapper<Box, One> RENAMED_TEXT = map(Box.class).to(One.class).set(One::n).from(Box::text);\n" +
          "  Mapper<Box, Wide> WIDENED = map(Box.class).to(Wide.class);\n" +
          "  Mapper<Box, One> OR_ELSE = map(Box.class).to(One.class).set(One::n).from(Box::qty).orElse(5);\n" +
          "  Mapper<Box, One> STEPS_OR_ELSE = map(Box.class).to(One.class).set(One::n).from(Box::inner, Inner::n).orElse(6);\n" +
          "  Mapper<Box, One> USING_OR_ELSE = map(Box.class).to(One.class).set(One::n).fromService(Counter::count).orElse(7);\n" +
          "  Mapper<Box, One> FIXED = map(Box.class).to(One.class).set(One::n).to(null);\n" +
          "  Mapper<Opt, One> OPTIONAL = map(Opt.class).to(One.class);\n" +
          "  Mapper<Text, One> TEXT = map(Text.class).to(One.class);\n" +
          "  Mapper<Line, ItemBean> SETTERS = map(Line.class).to(ItemBean.class);\n" +
          "  Mapper<Line, ItemBuilt> BUILDER = map(Line.class).to(ItemBuilt.class);\n" +
          "  Mapper<Line, ItemMade> CONSTRUCTOR = map(Line.class).to(ItemMade.class);\n" +
          "  Mapper<Cart, CartView> CART = map(Cart.class).to(CartView.class);\n" +
          "  Mapper<Flag, OnBean> BOXED_SETTER = map(Flag.class).to(OnBean.class);\n" +
          "  Mapper<Flag, BoxedMade> BOXED_CONSTRUCTOR = map(Flag.class).to(BoxedMade.class);\n" +
          "  Mapper<Flag, BoxedMade> BOXED_WORD = map(Flag.class).to(BoxedMade.class).set(BoxedMade::getN).from(Flag::m);\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "np.Scenarios",
        "package np;\n\n" +
          "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "import io.github.eschizoid.telescope.conversion.RefusedValueException;\n" +
          "import java.util.*;\n" +
          "import java.util.function.Supplier;\n\n" +
          "public final class Scenarios {\n\n" +
          "  static String shown(final Supplier<?> run) {\n" +
          "    try {\n      return String.valueOf(run.get());\n" +
          "    } catch (final RefusedValueException e) {\n      return \"RefusedValueException: \" + e.getMessage();\n" +
          "    } catch (final IllegalArgumentException e) {\n      return \"refused: \" + e.getMessage().lines().findFirst().orElse(\"\");\n    }\n" +
          "  }\n\n" +
          "  static Boxes boxes(final int missing) {\n" +
          "    return new Boxes(missing == 0 ? null : true, missing == 1 ? null : (byte) 1, missing == 2 ? null : (short) 2,\n" +
          "      missing == 3 ? null : 3, missing == 4 ? null : 4L, missing == 5 ? null : 5f, missing == 6 ? null : 6d,\n" +
          "      missing == 7 ? null : 'c');\n" +
          "  }\n\n" +
          "  static String each(final Mapper<Boxes, ?> mapper) {\n" +
          "    final var out = new ArrayList<String>();\n" +
          "    for (var missing = 0; missing < 8; missing++) {\n" +
          "      final var m = missing;\n" +
          "      out.add(shown(() -> mapper.map(boxes(m))));\n" +
          "    }\n" +
          "    return String.join(\"\\n\", out);\n" +
          "  }\n\n" +
          "  public static String byName() { return each(Mappers.BY_NAME); }\n\n" +
          "  public static String renamed() { return each(Mappers.RENAMED); }\n\n" +
          "  public static String words() {\n" +
          "    final var none = new Box(null, null, Optional.empty(), null, null);\n" +
          "    final var nullInner = new Box(null, new Inner(null), null, null, null);\n" +
          "    final var counter = new Counter();\n" +
          "    return String.join(\"\\n\", List.of(\n" +
          "      shown(() -> Mappers.FROM.map(none)),\n" +
          "      shown(() -> Mappers.STEPS.map(none)),\n" +
          "      shown(() -> Mappers.STEPS.map(nullInner)),\n" +
          "      shown(() -> Mappers.LAMBDA.map(none)),\n" +
          "      shown(() -> Mappers.USING.with(counter).map(none)),\n" +
          "      shown(() -> Mappers.RENAMED_OPT.map(none)),\n" +
          "      shown(() -> Mappers.RENAMED_OPT.map(nullInner)),\n" +
          "      shown(() -> Mappers.RENAMED_TEXT.map(none)),\n" +
          "      shown(() -> Mappers.WIDENED.map(none)),\n" +
          "      shown(() -> Mappers.OPTIONAL.map(new Opt(Optional.empty()))),\n" +
          "      shown(() -> Mappers.OPTIONAL.map(new Opt(null))),\n" +
          "      shown(() -> Mappers.TEXT.map(new Text(null)))\n" +
          "    ));\n" +
          "  }\n\n" +
          "  public static String defaults() {\n" +
          "    final var none = new Box(null, null, Optional.empty(), null, null);\n" +
          "    final var counter = new Counter();\n" +
          "    return String.join(\" \", List.of(\n" +
          "      shown(() -> Mappers.OR_ELSE.map(none)),\n" +
          "      shown(() -> Mappers.STEPS_OR_ELSE.map(none)),\n" +
          "      shown(() -> Mappers.USING_OR_ELSE.with(counter).map(none)),\n" +
          "      shown(() -> Mappers.FIXED.map(none)),\n" +
          "      shown(() -> Mappers.FROM.map(new Box(4, null, null, null, null)))\n" +
          "    ));\n" +
          "  }\n\n" +
          "  public static String targets() {\n" +
          "    final var line = new Line(\"PEN\", null);\n" +
          "    return String.join(\"\\n\", List.of(\n" +
          "      shown(() -> Mappers.SETTERS.map(line)),\n" +
          "      shown(() -> Mappers.BUILDER.map(line)),\n" +
          "      shown(() -> Mappers.CONSTRUCTOR.map(line)),\n" +
          "      shown(() -> Mappers.SETTERS.map(new Line(\"PEN\", 2)))\n" +
          "    ));\n" +
          "  }\n\n" +
          "  public static String boxedGetters() {\n" +
          "    final var none = new Flag(null, null, null);\n" +
          "    return String.join(\"\\n\", List.of(\n" +
          "      shown(() -> Mappers.BOXED_SETTER.map(none)),\n" +
          "      shown(() -> Mappers.BOXED_CONSTRUCTOR.map(none)),\n" +
          "      shown(() -> Mappers.BOXED_WORD.map(none)),\n" +
          "      shown(() -> Mappers.BOXED_SETTER.map(new Flag(false, 1, 2))),\n" +
          "      shown(() -> Mappers.BOXED_WORD.map(new Flag(null, null, 2)))\n" +
          "    ));\n" +
          "  }\n\n" +
          "  public static String nested() {\n" +
          "    final var ok = new Line(\"BAG\", 1);\n" +
          "    final var bad = new Line(\"PEN\", null);\n" +
          "    return String.join(\"\\n\", List.of(\n" +
          "      shown(() -> Mappers.CART.map(new Cart(bad, List.of(), Set.of(), Map.of()))),\n" +
          "      shown(() -> Mappers.CART.map(new Cart(ok, List.of(ok, bad), Set.of(), Map.of()))),\n" +
          "      shown(() -> Mappers.CART.map(new Cart(ok, List.of(), Set.of(bad), Map.of()))),\n" +
          "      shown(() -> Mappers.CART.map(new Cart(ok, List.of(), Set.of(), Map.of(\"k\", bad))))\n" +
          "    ));\n" +
          "  }\n" +
          "}\n"
      )
    );
  }

  private static String both(final String method) {
    final var runtime = ApplyColumns.run(columns.runtime, "np.Scenarios", method);
    final var generated = ApplyColumns.run(columns.generated, "np.Scenarios", method);
    assertEquals(runtime, generated, "the runtime path and the generated code agree");
    return runtime;
  }

  @Test
  @DisplayName("a null of each of the eight wrappers into its primitive, by name, is refused naming the property")
  void byName() {
    assertEquals(
      String.join(
        "\n",
        "refused: Mappers.BY_NAME could not make a Prims: z (a value is needed here)",
        "refused: Mappers.BY_NAME could not make a Prims: b (a value is needed here)",
        "refused: Mappers.BY_NAME could not make a Prims: s (a value is needed here)",
        "refused: Mappers.BY_NAME could not make a Prims: i (a value is needed here)",
        "refused: Mappers.BY_NAME could not make a Prims: l (a value is needed here)",
        "refused: Mappers.BY_NAME could not make a Prims: f (a value is needed here)",
        "refused: Mappers.BY_NAME could not make a Prims: d (a value is needed here)",
        "refused: Mappers.BY_NAME could not make a Prims: c (a value is needed here)"
      ),
      both("byName")
    );
  }

  @Test
  @DisplayName(
    "a null of each of the eight wrappers into its primitive under another name is refused naming the source"
  )
  void renamed() {
    assertEquals(
      String.join(
        "\n",
        "refused: Mappers.RENAMED could not make a Renamed: z (a value is needed here)",
        "refused: Mappers.RENAMED could not make a Renamed: b (a value is needed here)",
        "refused: Mappers.RENAMED could not make a Renamed: s (a value is needed here)",
        "refused: Mappers.RENAMED could not make a Renamed: i (a value is needed here)",
        "refused: Mappers.RENAMED could not make a Renamed: l (a value is needed here)",
        "refused: Mappers.RENAMED could not make a Renamed: f (a value is needed here)",
        "refused: Mappers.RENAMED could not make a Renamed: d (a value is needed here)",
        "refused: Mappers.RENAMED could not make a Renamed: c (a value is needed here)"
      ),
      both("renamed")
    );
  }

  @Test
  @DisplayName(
    "a null from steps, through a null on the way, a lambda, a bean, an empty Optional or a text is refused as an IllegalArgumentException"
  )
  void words() {
    assertEquals(
      String.join(
        "\n",
        "refused: Mappers.FROM could not make an One: qty (a value is needed here)",
        "refused: Mappers.STEPS could not make an One: inner.n (a value is needed here)",
        "refused: Mappers.STEPS could not make an One: inner.n (a value is needed here)",
        "refused: Mappers.LAMBDA could not make an One: n (a value is needed here)",
        "refused: Mappers.USING could not make an One: n (a value is needed here)",
        "refused: Mappers.RENAMED_OPT could not make an One: opt (a value is needed here)",
        "refused: Mappers.RENAMED_OPT could not make an One: opt (a value is needed here)",
        "refused: Mappers.RENAMED_TEXT could not make an One: text (a value is needed here)",
        "refused: Mappers.WIDENED could not make a Wide: big (a value is needed here)",
        "refused: Mappers.OPTIONAL could not make an One: n (a value is needed here)",
        "refused: Mappers.OPTIONAL could not make an One: n (a value is needed here)",
        "refused: Mappers.TEXT could not make an One: n (a value is needed here)"
      ),
      both("words")
    );
  }

  @Test
  @DisplayName("an orElse gives its value where a null would be refused, and to(null) writes the default on purpose")
  void defaults() {
    assertEquals("One[n=5] One[n=6] One[n=7] One[n=0] One[n=4]", both("defaults"));
  }

  @Test
  @DisplayName("a bean built through its setters, its builder or its constructor refuses the null, not its own value")
  void targets() {
    assertEquals(
      String.join(
        "\n",
        "refused: Mappers.SETTERS could not make an ItemBean: quantity (a value is needed here)",
        "refused: Mappers.BUILDER could not make an ItemBuilt: quantity (a value is needed here)",
        "refused: Mappers.CONSTRUCTOR could not make an ItemMade: quantity (a value is needed here)",
        "PENx2"
      ),
      both("targets")
    );
  }

  @Test
  @DisplayName(
    "what writes decides, not the getter: a boxed getter with a primitive setter, constructor or word refuses"
  )
  void boxedGetters() {
    assertEquals(
      String.join(
        "\n",
        "refused: Mappers.BOXED_SETTER could not make an OnBean: on (a value is needed here)",
        "refused: Mappers.BOXED_CONSTRUCTOR could not make a BoxedMade: n (a value is needed here)",
        "refused: Mappers.BOXED_WORD could not make a BoxedMade: m (a value is needed here)",
        "on=false",
        "n=2"
      ),
      both("boxedGetters")
    );
  }

  @Test
  @DisplayName("below the mapper's own pair, the refusal names the object, the list position and the map key")
  void nested() {
    assertEquals(
      String.join(
        "\n",
        "refused: Mappers.CART could not make a CartView: one.quantity (a value is needed here)",
        "refused: Mappers.CART could not make a CartView: lines[1].quantity (a value is needed here)",
        "refused: Mappers.CART could not make a CartView: set.quantity (a value is needed here)",
        "refused: Mappers.CART could not make a CartView: byKey[k].quantity (a value is needed here)"
      ),
      both("nested")
    );
  }
}
