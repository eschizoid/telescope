package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.TreeMap;
import java.util.function.Function;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The processor on a field initialised by a {@code map(...).to(...)} chain, with no annotation:
 * what it generates, and each mistake it refuses at compile time in the words the runtime path
 * uses.
 */
class MapChainProcessorTest {

  static final List<JavaFileObject> SHOP = List.of(
    ProcessorHarness.source("shop.Customer", "package shop; public record Customer(String name, String email) {}"),
    ProcessorHarness.source("shop.CartItem", "package shop; public record CartItem(String sku, int quantity) {}"),
    ProcessorHarness.source("shop.Delivery", "package shop; public enum Delivery { STANDARD, EXPRESS }"),
    ProcessorHarness.source("shop.Payment", "package shop; public sealed interface Payment permits Card, PayPal {}"),
    ProcessorHarness.source(
      "shop.Card",
      "package shop; public record Card(String last4, String token) implements Payment {}"
    ),
    ProcessorHarness.source("shop.PayPal", "package shop; public record PayPal(String email) implements Payment {}"),
    ProcessorHarness.source(
      "shop.PaymentShown",
      "package shop; public sealed interface PaymentShown permits CardShown, PayPalShown {}"
    ),
    ProcessorHarness.source(
      "shop.CardShown",
      "package shop; public record CardShown(String last4) implements PaymentShown {}"
    ),
    ProcessorHarness.source(
      "shop.PayPalShown",
      "package shop; public record PayPalShown(String email) implements PaymentShown {}"
    ),
    ProcessorHarness.source(
      "shop.Checkout",
      """
      package shop;
      import java.util.List;
      public record Checkout(String number, Customer customer, List<CartItem> items, Payment payment, Delivery delivery) {}
      """
    ),
    ProcessorHarness.source(
      "shop.Item",
      """
      package shop;
      import java.math.BigDecimal;
      public class Item {
        private String sku;
        private int quantity;
        private BigDecimal price;
        public String getSku() { return sku; }
        public void setSku(final String sku) { this.sku = sku; }
        public int getQuantity() { return quantity; }
        public void setQuantity(final int quantity) { this.quantity = quantity; }
        public BigDecimal getPrice() { return price; }
        public void setPrice(final BigDecimal price) { this.price = price; }
      }
      """
    ),
    ProcessorHarness.source(
      "shop.Order",
      """
      package shop;
      import java.math.BigDecimal;
      import java.time.Instant;
      import java.util.List;
      public class Order {
        private String number;
        private Customer customer;
        private List<Item> items;
        private Payment payment;
        private Delivery delivery;
        private BigDecimal margin;
        private Instant placedAt;
        public String getNumber() { return number; }
        public void setNumber(final String number) { this.number = number; }
        public Customer getCustomer() { return customer; }
        public void setCustomer(final Customer customer) { this.customer = customer; }
        public List<Item> getItems() { return items; }
        public void setItems(final List<Item> items) { this.items = items; }
        public Payment getPayment() { return payment; }
        public void setPayment(final Payment payment) { this.payment = payment; }
        public Delivery getDelivery() { return delivery; }
        public void setDelivery(final Delivery delivery) { this.delivery = delivery; }
        public BigDecimal getMargin() { return margin; }
        public void setMargin(final BigDecimal margin) { this.margin = margin; }
        public Instant getPlacedAt() { return placedAt; }
        public void setPlacedAt(final Instant placedAt) { this.placedAt = placedAt; }
        public BigDecimal total() { return BigDecimal.TEN; }
      }
      """
    ),
    ProcessorHarness.source(
      "shop.Receipt",
      """
      package shop;
      import java.math.BigDecimal;
      public record Receipt(String number, String customerName, BigDecimal total, PaymentShown payment) {}
      """
    ),
    ProcessorHarness.source("shop.PickLine", "package shop; public record PickLine(String sku, int quantity) {}"),
    ProcessorHarness.source(
      "shop.PickList",
      """
      package shop;
      import java.util.List;
      public record PickList(String number, String delivery, List<PickLine> items) {}
      """
    ),
    ProcessorHarness.source(
      "shop.Catalog",
      """
      package shop;
      import java.math.BigDecimal;
      public class Catalog {
        public BigDecimal price(final CartItem item) { return BigDecimal.ONE; }
      }
      """
    ),
    ProcessorHarness.source(
      "shop.Pricing",
      """
      package shop;
      import java.math.BigDecimal;
      public class Pricing {
        public BigDecimal margin(final Checkout checkout) { return BigDecimal.ONE; }
      }
      """
    )
  );

  static final String MAPPERS = """
    package shop;

    import static io.github.eschizoid.telescope.Telescope.map;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import java.time.Clock;

    public interface OrderMappers {

      Mapper<CartItem, Item> ITEM = map(CartItem.class).to(Item.class)
          .set(Item::getPrice).using(Catalog::price);

      Mapper<Checkout, Order> ORDER = map(Checkout.class).to(Order.class)
          .each(Order::getItems, ITEM)
          .set(Order::getMargin).using(Pricing::margin)
          .set(Order::getPlacedAt).using(Clock::instant);

      Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
          .set(Receipt::customerName).from(Order::getCustomer, Customer::name)
          .set(Receipt::total).from(Order::total);

      Mapper<Order, PickList> PICK_LIST = map(Order.class).to(PickList.class);
    }
    """;

  static ProcessorHarness.Compilation compile(final String mappers, final JavaFileObject... extra) {
    final var sources = new ArrayList<>(SHOP);
    sources.add(ProcessorHarness.source("shop.OrderMappers", mappers));
    sources.addAll(List.of(extra));
    return ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
  }

  private static List<String> errors(final ProcessorHarness.Compilation compilation) {
    final var errors = new ArrayList<String>();
    for (final var diagnostic : compilation.diagnostics()) {
      if (diagnostic.getKind() == Diagnostic.Kind.ERROR) errors.add(diagnostic.getMessage(Locale.ROOT));
    }
    return errors;
  }

  @Test
  @DisplayName("the shop's chains compile into a bridge each, with no annotation")
  void shopCompiles() {
    final var compiled = compile(MAPPERS);
    assertTrue(compiled.success(), () -> compiled.errorMessages());
    for (final var bridge : List.of(
      "shop.OrderMappers_ITEM",
      "shop.OrderMappers_ORDER",
      "shop.OrderMappers_RECEIPT",
      "shop.OrderMappers_PICK_LIST"
    )) {
      assertTrue(compiled.generated().containsKey(bridge), () -> bridge + " in " + compiled.generated().keySet());
    }
  }

  @Test
  @DisplayName("the generated mapper of a chain reads each property once and calls what the chain names")
  void generatedSourceReadsLikeCode() {
    final var compiled = compile(MAPPERS);
    assertTrue(compiled.success(), compiled::errorMessages);
    final var receipt = compiled.generated().get("shop.OrderMappers_RECEIPT");
    final var forward = receipt.substring(
      receipt.indexOf("public static shop.Receipt forward"),
      receipt.indexOf("\n  }\n", receipt.indexOf("public static shop.Receipt forward")) + 4
    );
    assertEquals(
      List.of(
        "public static shop.Receipt forward(final shop.Order s) {",
        "if (s == null) return null;",
        "final java.lang.String __fs_number = s.getNumber();",
        "final shop.Customer __fs_customer = s.getCustomer();",
        "final java.lang.String __fs_customer__name = __fs_customer == null ? null : __fs_customer.name();",
        "final shop.Payment __fs_payment = s.getPayment();",
        "final shop.PaymentShown __cv_payment = switch (0) { default -> { try { yield" +
          " OrderMappers_RECEIPT_PaymentToPaymentShown.forward(__fs_payment);",
        "} catch (final io.github.eschizoid.telescope.conversion.RefusedValueException __refusedValue) { throw" +
          " io.github.eschizoid.telescope.conversion.ContainerCopy.under(__refusedValue, \"payment\");",
        "} catch (final java.lang.IllegalArgumentException __needed) { throw" +
          " io.github.eschizoid.telescope.conversion.ContainerCopy.under(__needed, \"payment\");",
        "} } };",
        "final java.math.BigDecimal __cv_total = switch (0) { default -> { try { yield s.total();",
        "} catch (final RuntimeException __failure) { throw io.github.eschizoid.telescope.conversion.MappedAt.at(" +
          "__failure, \"in OrderMappers.RECEIPT, set(Receipt::total)\");",
        "} } };",
        "return new shop.Receipt(__fs_number, __fs_customer__name, __cv_total, __cv_payment);",
        "}"
      ),
      forward
        .lines()
        .map(String::strip)
        .filter(line -> !line.isEmpty())
        .toList()
    );
    assertTrue(receipt.contains("Generated by telescope-codegen for the mapper OrderMappers.RECEIPT."), receipt);
    assertFalse(receipt.contains(" patch("), receipt);
    assertFalse(receipt.contains("public static shop.Order backward"), receipt);
    assertTrue(receipt.contains("converts forward only"), receipt);
  }

  @Test
  @DisplayName("a set with neither from nor using is no mapper, so the field does not compile")
  void setAloneDoesNotCompile() {
    final var compiled = compile(
      """
      package shop;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public interface OrderMappers {
        Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class).set(Receipt::total);
      }
      """
    );
    assertFalse(compiled.success());
    assertTrue(compiled.hasError("incompatible types"), compiled::errorMessages);
  }

  @Test
  @DisplayName("a field declared as a mapper whose chain the processor cannot read is warned on, naming why")
  void unreadableChainIsWarnedOn() {
    final var compiled = compile(
      """
      package shop;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public interface OrderMappers {
        Mapper<Order, PickList> PICK_LIST = map(Order.class).to(PickList.class).beforeForward(o -> {});
      }
      """
    );
    final var warnings = new ArrayList<String>();
    for (final var diagnostic : compiled.diagnostics()) {
      if (diagnostic.getKind() == Diagnostic.Kind.WARNING) warnings.add(diagnostic.getMessage(Locale.ROOT));
    }
    assertTrue(
      warnings.contains(
        "OrderMappers.PICK_LIST: the processor cannot read this mapper, since beforeForward(...) is not a word of a" +
          " map(...).to(...) mapper, which takes set, from, using, to, orElse and each, so no code is generated for" +
          " it and it works out each conversion as it runs, which is slower"
      ),
      () -> String.join("\n", warnings)
    );
    assertFalse(compiled.generated().containsKey("shop.OrderMappers_PICK_LIST"));
  }

  @Test
  @DisplayName("a lambda given to from fills the property, the generated mapper calling the function the chain holds")
  void lambdaFillsTheProperty() {
    final var compiled = compile(
      """
      package shop;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public interface OrderMappers {
        Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
            .set(Receipt::customerName).from(o -> o.getCustomer().name())
            .set(Receipt::total).from(Order::total);
      }
      """
    );
    assertEquals(List.of(), errors(compiled));
    assertTrue(compiled.generated().get("shop.OrderMappers_RECEIPT").contains("__fn0().apply(s)"), () ->
      compiled.generated().get("shop.OrderMappers_RECEIPT")
    );
  }

  @Test
  @DisplayName("from of a step and a mapper and from of two steps resolve apart, since Mapper is a class")
  void forwardMapperIsNoFunctionalInterface() {
    // Were Mapper an interface of one abstract method, a method reference would fit it, and
    // from(step, MAPPER) and from(step, step) would be ambiguous for every call of either.
    assertFalse(Mapper.class.isInterface(), "Mapper must stay a class");
    final var sources = new ArrayList<>(SHOP);
    sources.add(
      ProcessorHarness.source(
        "shop.OrderMappers",
        """
        package shop;
        import static io.github.eschizoid.telescope.Telescope.map;
        import io.github.eschizoid.telescope.conversion.Mapper;
        public interface OrderMappers {
          Mapper<Payment, PaymentShown> SHOWN = map(Payment.class).to(PaymentShown.class);
          Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
              .set(Receipt::customerName).from(Order::getCustomer, Customer::name)
              .set(Receipt::payment).from(Order::getPayment, SHOWN)
              .set(Receipt::total).from(Order::total);
        }
        """
      )
    );
    final var compiled = ProcessorHarness.compileFully(List.of(), List.of(), sources.toArray(JavaFileObject[]::new));
    assertTrue(compiled.success(), compiled::errorMessages);
  }

  private static final JavaFileObject TEXTS = ProcessorHarness.source(
    "shop.Texts",
    """
    package shop;
    public final class Texts {
      public static java.time.format.DateTimeFormatter day = java.time.format.DateTimeFormatter.ISO_DATE;
      public static String shout(final String s) { return s.toUpperCase(); }
      public static String none() { return "-"; }
      public static io.github.eschizoid.telescope.MapChain.Fallback<String> later() { return Texts::none; }
    }
    """
  );

  @Test
  @DisplayName("a chain's steps are called directly, a null skips the rest, and a value made in place is read from it")
  void stepsAreCalledDirectly() {
    final var compiled = compile(
      """
      package shop;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public interface OrderMappers {
        Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
            .set(Receipt::customerName).from(Order::getCustomer, Customer::name, String::trim).orElse("walk-in")
            .set(Receipt::number).from(Order::getNumber, Texts::shout).orElse(Texts::none)
            .set(Receipt::total).to(new java.math.BigDecimal("1.00"));
      }
      """,
      TEXTS
    );
    assertTrue(compiled.success(), compiled::errorMessages);
    final var receipt = compiled.generated().get("shop.OrderMappers_RECEIPT");
    for (final var line : List.of(
      "final shop.Customer __s1 = s.getCustomer();",
      "if (__s1 == null) return null;",
      "final java.lang.String __s2 = __s1.name();",
      "if (__s2 == null) return null;",
      "return __s2.trim();",
      "return shop.Texts.shout(__s1);",
      "return value != null ? value : \"walk-in\";",
      "return value != null ? value : shop.Texts.none();",
      "static final java.math.BigDecimal __total = (java.math.BigDecimal)" +
        " io.github.eschizoid.telescope.MapChain.given(shop.OrderMappers.RECEIPT, \"total\");"
    )) {
      assertTrue(receipt.lines().map(String::strip).anyMatch(line::equals), () -> line + " in\n" + receipt);
    }
  }

  @Test
  @DisplayName(
    "a value refused in a mapper holding no reference is named by the property and the position it was sent at," +
      " on both paths"
  )
  void refusalsArePlacedWithoutReferences() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source("placed.Line", "package placed; public record Line(String sku) {}"),
      ProcessorHarness.source("placed.LineView", "package placed; public record LineView(String sku, int price) {}"),
      ProcessorHarness.source(
        "placed.Order",
        "package placed; public record Order(java.util.List<Line> lines, Line gift) {}"
      ),
      ProcessorHarness.source(
        "placed.Receipt",
        "package placed; public record Receipt(java.util.List<LineView> lines, LineView gift) {}"
      ),
      ProcessorHarness.source(
        "placed.Prices",
        """
        package placed;
        import io.github.eschizoid.telescope.conversion.RefusedValueException;
        public class Prices {
          public int price(final Line line) {
            if (line.sku().equals("pen")) throw new RefusedValueException("sku", "no product with SKU pen");
            return 3;
          }
        }
        """
      ),
      ProcessorHarness.source(
        "placed.Mappers",
        """
        package placed;
        import static io.github.eschizoid.telescope.Telescope.map;
        import io.github.eschizoid.telescope.conversion.Mapper;
        import io.github.eschizoid.telescope.conversion.RefusedValueException;
        import java.util.List;
        public interface Mappers {
          Mapper<Line, LineView> LINE = map(Line.class).to(LineView.class).set(LineView::price).using(Prices::price);
          Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
              .each(Receipt::lines, LINE)
              .set(Receipt::gift).from(Order::gift, LINE);
          static String refused(final Order order) {
            try {
              return "mapped " + RECEIPT.with(new Prices()).map(order);
            } catch (final RefusedValueException e) {
              return e.getField() + " | " + e.getMessage();
            }
          }
          static String inLines() {
            return refused(new Order(List.of(new Line("mug"), new Line("pen")), new Line("mug")));
          }
          static String inGift() {
            return refused(new Order(List.of(new Line("mug")), new Line("pen")));
          }
        }
        """
      )
    );
    assertTrue(columns.processed.generated().containsKey("placed.Mappers_RECEIPT"));
    for (final var column : List.of(columns.runtime, columns.generated)) {
      assertEquals(
        "lines[1].sku | lines[1].sku: no product with SKU pen",
        ApplyColumns.run(column, "placed.Mappers", "inLines"),
        column == columns.runtime ? "runtime" : "generated"
      );
      assertEquals(
        "gift.sku | gift.sku: no product with SKU pen",
        ApplyColumns.run(column, "placed.Mappers", "inGift"),
        column == columns.runtime ? "runtime" : "generated"
      );
    }
  }

  @Test
  @DisplayName(
    "set(...).to(null) leaves a property empty on purpose, null, a primitive's default or an empty optional, whatever" +
      " the class initializes it to, on both paths"
  )
  void toNullLeavesItEmpty() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source("empty.Placed", "package empty; public record Placed(String number) {}"),
      ProcessorHarness.source(
        "empty.Slip",
        "package empty; public record Slip(String number, String giftNote, int boxes, Integer bags," +
          " java.util.Optional<String> tracking) {}"
      ),
      ProcessorHarness.source(
        "empty.Mappers",
        """
        package empty;
        import static io.github.eschizoid.telescope.Telescope.map;
        import io.github.eschizoid.telescope.conversion.Mapper;
        public interface Mappers {
          Mapper<Placed, Slip> SLIP = map(Placed.class).to(Slip.class)
              .set(Slip::giftNote).to(null)
              .set(Slip::boxes).to(null)
              .set(Slip::bags).to((Integer) null)
              .set(Slip::tracking).to(null);
          Mapper<Placed, Label> LABEL = map(Placed.class).to(Label.class)
              .set(Label::getNote).to(null)
              .set(Label::getBoxes).to(null)
              .set(Label::getTracking).to(null);
          static String slip() { return SLIP.map(new Placed("A-1")).toString(); }
          static String label() { return LABEL.map(new Placed("A-1")).toString(); }
        }
        """
      ),
      ProcessorHarness.source(
        "empty.Label",
        """
        package empty;
        public class Label {
          private String number; private String note = "held"; private int boxes = 3;
          private java.util.Optional<String> tracking = java.util.Optional.of("held");
          public String getNumber() { return number; } public void setNumber(String v) { number = v; }
          public String getNote() { return note; } public void setNote(String v) { note = v; }
          public int getBoxes() { return boxes; } public void setBoxes(int v) { boxes = v; }
          public java.util.Optional<String> getTracking() { return tracking; }
          public void setTracking(java.util.Optional<String> v) { tracking = v; }
          public String toString() { return number + ":" + note + ":" + boxes + ":" + tracking; }
        }
        """
      )
    );
    for (final var column : List.of(columns.runtime, columns.generated)) {
      assertEquals(
        "A-1:null:0:Optional.empty",
        ApplyColumns.run(column, "empty.Mappers", "label"),
        column == columns.runtime ? "runtime" : "generated"
      );
    }
    final var expected = "Slip[number=A-1, giftNote=null, boxes=0, bags=null, tracking=Optional.empty]";
    assertEquals(expected, ApplyColumns.run(columns.runtime, "empty.Mappers", "slip"));
    assertEquals(expected, ApplyColumns.run(columns.generated, "empty.Mappers", "slip"));
    assertTrue(
      columns.processed.generated().containsKey("empty.Mappers_SLIP"),
      columns.processed.generated().keySet()::toString
    );
  }

  @Test
  @DisplayName(
    "setOnce(...).to(null) writes a new element's property empty, null, a primitive's default or an empty optional" +
      " whatever the class initializes it to, and leaves a held one as it is, on both paths"
  )
  void setOnceToNullLeavesANewElementEmpty() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source("once.LineEdit", "package once; public record LineEdit(Long id, String sku) {}"),
      ProcessorHarness.source("once.Changes", "package once; public record Changes(java.util.List<LineEdit> lines) {}"),
      ProcessorHarness.source(
        "once.Line",
        """
        package once;
        public class Line {
          private Long id; private String sku; private String note = "held"; private int boxes = 3;
          public Long getId() { return id; } public void setId(Long v) { id = v; }
          public String getSku() { return sku; } public void setSku(String v) { sku = v; }
          public String getNote() { return note; } public void setNote(String v) { note = v; }
          public int getBoxes() { return boxes; } public void setBoxes(int v) { boxes = v; }
          private java.util.Optional<String> tag = java.util.Optional.of("held");
          public java.util.Optional<String> getTag() { return tag; }
          public void setTag(java.util.Optional<String> v) { tag = v; }
          public String toString() { return id + ":" + sku + ":" + note + ":" + boxes + ":" + tag; }
        }
        """
      ),
      ProcessorHarness.source(
        "once.Order",
        """
        package once;
        public class Order {
          private java.util.List<Line> lines = new java.util.ArrayList<>();
          public java.util.List<Line> getLines() { return lines; } public void setLines(java.util.List<Line> v) { lines = v; }
        }
        """
      ),
      ProcessorHarness.source(
        "once.Mappers",
        """
        package once;
        import static io.github.eschizoid.telescope.Telescope.apply;
        import io.github.eschizoid.telescope.conversion.Updater;
        import java.util.List;
        public interface Mappers {
          Updater<LineEdit, Line> LINE = apply(LineEdit.class).to(Line.class)
              .matching(Line::getId)
              .setOnce(Line::getNote).to(null)
              .setOnce(Line::getBoxes).to(null)
              .setOnce(Line::getTag).to(null);
          Updater<Changes, Order> ORDER = apply(Changes.class).to(Order.class).each(Order::getLines, LINE);
          static String lines() {
            final var held = new Line();
            held.setId(1L);
            held.setSku("BAG");
            final var order = new Order();
            order.getLines().add(held);
            ORDER.update(order, new Changes(List.of(new LineEdit(1L, "PEN"), new LineEdit(null, "HAT"))));
            return order.getLines().toString();
          }
        }
        """
      )
    );
    for (final var column : List.of(columns.runtime, columns.generated)) {
      assertEquals(
        "[1:PEN:held:3:Optional[held], null:HAT:null:0:Optional.empty]",
        ApplyColumns.run(column, "once.Mappers", "lines"),
        column == columns.runtime ? "runtime" : "generated"
      );
    }
    assertTrue(columns.processed.generated().containsKey("once.Mappers_LINE"));
  }

  @Test
  @DisplayName(
    "a list of values changes through the class's adder and remover, on update and replace, in the order sent," +
      " on both paths"
  )
  void valuesGoThroughTheAdderAndTheRemover() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source(
        "tags.TagChanges",
        "package tags; public record TagChanges(java.util.List<String> tags) {}"
      ),
      ProcessorHarness.source(
        "tags.Tagged",
        """
        package tags;
        import java.util.ArrayList;
        import java.util.List;
        public class Tagged {
          public static final List<String> CALLS = new ArrayList<>();
          private final List<String> tags = new ArrayList<>(List.of("gift"));
          public List<String> getTags() { return tags; }
          public void addTag(String tag) { CALLS.add("+" + tag); if (!tags.contains(tag)) tags.add(tag); }
          public void removeTag(String tag) { CALLS.add("-" + tag); tags.remove(tag); }
        }
        """
      ),
      ProcessorHarness.source(
        "tags.Mappers",
        """
        package tags;
        import static io.github.eschizoid.telescope.Telescope.apply;
        import io.github.eschizoid.telescope.conversion.Updater;
        import java.util.List;
        public interface Mappers {
          Updater<TagChanges, Tagged> TAGS = apply(TagChanges.class).to(Tagged.class);
          static String run() {
            final var updated = TAGS.update(new Tagged(), new TagChanges(List.of("rush", "gift", "rush")));
            final var first = updated.getTags() + " " + Tagged.CALLS;
            Tagged.CALLS.clear();
            final var replaced = TAGS.replace(new Tagged(), new TagChanges(List.of()));
            final var second = replaced.getTags() + " " + Tagged.CALLS;
            Tagged.CALLS.clear();
            return first + " | " + second;
          }
        }
        """
      )
    );
    for (final var column : List.of(columns.runtime, columns.generated)) {
      assertEquals("[rush, gift] [+rush, +rush] | [] [-gift]", ApplyColumns.run(column, "tags.Mappers", "run"));
    }
    assertTrue(columns.processed.generated().containsKey("tags.Mappers_TAGS"));
  }

  @Test
  @DisplayName(
    "setOnce(...).from(...) writes a property when an element is made; sent again for a held one, the same value" +
      " is fine and another is refused before anything is written, on both paths"
  )
  void setOnceFromRefusesAnotherValueForAHeldElement() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source(
        "once.LineEdit",
        "package once; public record LineEdit(Long id, String sku, Integer quantity) {}"
      ),
      ProcessorHarness.source("once.Changes", "package once; public record Changes(java.util.List<LineEdit> lines) {}"),
      ProcessorHarness.source(
        "once.Line",
        """
        package once;
        public class Line {
          private Long id; private String sku; private int quantity;
          public Long getId() { return id; } public void setId(Long v) { id = v; }
          public String getSku() { return sku; } public void setSku(String v) { sku = v; }
          public int getQuantity() { return quantity; } public void setQuantity(int v) { quantity = v; }
          public String toString() { return id + ":" + sku + "x" + quantity; }
        }
        """
      ),
      ProcessorHarness.source(
        "once.Order",
        """
        package once;
        public class Order {
          private java.util.List<Line> lines = new java.util.ArrayList<>();
          public java.util.List<Line> getLines() { return lines; } public void setLines(java.util.List<Line> v) { lines = v; }
        }
        """
      ),
      ProcessorHarness.source(
        "once.Mappers",
        """
        package once;
        import static io.github.eschizoid.telescope.Telescope.apply;
        import io.github.eschizoid.telescope.conversion.RefusedValueException;
        import io.github.eschizoid.telescope.conversion.Updater;
        import java.util.List;
        public interface Mappers {
          Updater<LineEdit, Line> LINE = apply(LineEdit.class).to(Line.class)
              .matching(Line::getId)
              .setOnce(Line::getSku).from(LineEdit::sku);
          Updater<Changes, Order> ORDER = apply(Changes.class).to(Order.class).each(Order::getLines, LINE);
          static Order order() {
            final var held = new Line();
            held.setId(1L);
            held.setSku("PEN");
            held.setQuantity(2);
            final var order = new Order();
            order.getLines().add(held);
            return order;
          }
          static String run() {
            final var same = ORDER.update(order(), new Changes(List.of(new LineEdit(1L, "PEN", 9), new LineEdit(null, "BAG", 1))));
            final var refused = order();
            String answer;
            try {
              ORDER.replace(refused, new Changes(List.of(new LineEdit(1L, "BAG", 9))));
              answer = "not refused";
            } catch (RefusedValueException e) {
              answer = e.getField() + ": " + e.getReason();
            }
            return same.getLines() + " | " + answer + " | " + refused.getLines();
          }
        }
        """
      )
    );
    for (final var column : List.of(columns.runtime, columns.generated)) {
      assertEquals(
        "[1:PENx9, null:BAGx1] | lines[0].sku: only a new element takes a sku | [1:PENx2]",
        ApplyColumns.run(column, "once.Mappers", "run")
      );
    }
    assertTrue(columns.processed.generated().containsKey("once.Mappers_LINE"));
  }

  @Test
  @DisplayName(
    "setOnce(...).from(...) on a held element: nothing sent keeps it whatever orElse gives a new one, a BigDecimal is" +
      " the same by compareTo, and another value is refused, on update and replace, on both paths"
  )
  void setOnceFromComparesWhatWasSent() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source(
        "same.LineEdit",
        "package same; public record LineEdit(Long id, String sku, java.math.BigDecimal price) {}"
      ),
      ProcessorHarness.source("same.Changes", "package same; public record Changes(java.util.List<LineEdit> lines) {}"),
      ProcessorHarness.source(
        "same.Line",
        """
        package same;
        public class Line {
          private Long id; private String sku; private java.math.BigDecimal price;
          public Long getId() { return id; } public void setId(Long v) { id = v; }
          public String getSku() { return sku; } public void setSku(String v) { sku = v; }
          public java.math.BigDecimal getPrice() { return price; } public void setPrice(java.math.BigDecimal v) { price = v; }
          public String toString() { return id + ":" + sku + "@" + price; }
        }
        """
      ),
      ProcessorHarness.source(
        "same.Order",
        """
        package same;
        public class Order {
          private java.util.List<Line> lines = new java.util.ArrayList<>();
          public java.util.List<Line> getLines() { return lines; } public void setLines(java.util.List<Line> v) { lines = v; }
          public String toString() { return lines.toString(); }
        }
        """
      ),
      ProcessorHarness.source(
        "same.Mappers",
        """
        package same;
        import static io.github.eschizoid.telescope.Telescope.apply;
        import io.github.eschizoid.telescope.conversion.RefusedValueException;
        import io.github.eschizoid.telescope.conversion.Updater;
        import java.math.BigDecimal;
        import java.util.List;
        public interface Mappers {
          Updater<LineEdit, Line> LINE = apply(LineEdit.class).to(Line.class)
              .matching(Line::getId)
              .setOnce(Line::getSku).from(LineEdit::sku).orElse("none")
              .setOnce(Line::getPrice).from(LineEdit::price);
          Updater<Changes, Order> ORDER = apply(Changes.class).to(Order.class).each(Order::getLines, LINE);
          static Order order() {
            final var held = new Line();
            held.setId(1L);
            held.setSku("PEN");
            held.setPrice(new BigDecimal("1.50"));
            final var order = new Order();
            order.getLines().add(held);
            return order;
          }
          static String change(final boolean replace, final LineEdit... lines) {
            final var order = order();
            try {
              if (replace) ORDER.replace(order, new Changes(List.of(lines)));
              else ORDER.update(order, new Changes(List.of(lines)));
              return order.toString();
            } catch (RefusedValueException e) {
              return e.getField() + ": " + e.getReason() + " " + order;
            }
          }
          static String keptOnReplace() {
            return change(true, new LineEdit(1L, null, new BigDecimal("1.5")), new LineEdit(null, null, BigDecimal.ONE));
          }
          static String keptOnUpdate() {
            return change(false, new LineEdit(1L, null, new BigDecimal("1.500")));
          }
          static String anotherPriceOnReplace() {
            return change(true, new LineEdit(1L, "PEN", new BigDecimal("2")));
          }
          static String anotherPriceOnUpdate() {
            return change(false, new LineEdit(1L, null, new BigDecimal("1.51")));
          }
        }
        """
      )
    );
    for (final var column : List.of(columns.runtime, columns.generated)) {
      final var path = column == columns.runtime ? "runtime" : "generated";
      assertEquals("[1:PEN@1.50, null:none@1]", ApplyColumns.run(column, "same.Mappers", "keptOnReplace"), path);
      assertEquals("[1:PEN@1.50]", ApplyColumns.run(column, "same.Mappers", "keptOnUpdate"), path);
      assertEquals(
        "lines[0].price: only a new element takes a price [1:PEN@1.50]",
        ApplyColumns.run(column, "same.Mappers", "anotherPriceOnReplace"),
        path
      );
      assertEquals(
        "lines[0].price: only a new element takes a price [1:PEN@1.50]",
        ApplyColumns.run(column, "same.Mappers", "anotherPriceOnUpdate"),
        path
      );
    }
  }

  @Test
  @DisplayName(
    "a new element sent a null for a primitive is refused before anything is written, on update and replace and" +
      " through a map's each, a held one keeps its own on update, and an orElse gives the value, on both paths"
  )
  void aNewElementIsComplete() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source(
        "whole.LineEdit",
        "package whole; public record LineEdit(Long id, String sku, Integer quantity) {}"
      ),
      ProcessorHarness.source(
        "whole.Changes",
        "package whole; public record Changes(java.util.List<LineEdit> lines) {}"
      ),
      ProcessorHarness.source(
        "whole.Line",
        """
        package whole;
        public class Line {
          private Long id; private String sku; private int quantity = 3;
          public Long getId() { return id; } public void setId(Long v) { id = v; }
          public String getSku() { return sku; } public void setSku(String v) { sku = v; }
          public int getQuantity() { return quantity; } public void setQuantity(int v) { quantity = v; }
          public String toString() { return id + ":" + sku + "x" + quantity; }
        }
        """
      ),
      ProcessorHarness.source(
        "whole.Order",
        """
        package whole;
        public class Order {
          private java.util.List<Line> lines = new java.util.ArrayList<>();
          public java.util.List<Line> getLines() { return lines; } public void setLines(java.util.List<Line> v) { lines = v; }
          public String toString() { return lines.toString(); }
        }
        """
      ),
      ProcessorHarness.source(
        "whole.Mappers",
        """
        package whole;
        import static io.github.eschizoid.telescope.Telescope.apply;
        import static io.github.eschizoid.telescope.Telescope.map;
        import io.github.eschizoid.telescope.conversion.Mapper;
        import io.github.eschizoid.telescope.conversion.RefusedValueException;
        import io.github.eschizoid.telescope.conversion.Updater;
        import java.util.List;
        import java.util.function.Supplier;
        public interface Mappers {
          Updater<LineEdit, Line> LINE = apply(LineEdit.class).to(Line.class).matching(Line::getId);
          Updater<Changes, Order> ORDER = apply(Changes.class).to(Order.class).each(Order::getLines, LINE);
          Updater<LineEdit, Line> ONE = apply(LineEdit.class).to(Line.class)
              .matching(Line::getId)
              .set(Line::getQuantity).from(LineEdit::quantity).orElse(1);
          Updater<Changes, Order> ORDER_ONE = apply(Changes.class).to(Order.class).each(Order::getLines, ONE);
          Mapper<Changes, Order> PLACE = map(Changes.class).to(Order.class).each(Order::getLines, LINE);
          static Order order() {
            final var held = new Line();
            held.setId(1L);
            held.setSku("PEN");
            held.setQuantity(2);
            final var order = new Order();
            order.getLines().add(held);
            return order;
          }
          static String refused(final Order order, final Supplier<Object> change) {
            try {
              return change.get().toString();
            } catch (RefusedValueException e) {
              return e.getField() + ": " + e.getReason() + " " + order;
            }
          }
          static String update() {
            final var order = order();
            return refused(order, () -> ORDER.update(order, new Changes(List.of(new LineEdit(1L, null, null), new LineEdit(null, "HAT", null)))));
          }
          static String replace() {
            final var order = order();
            return refused(order, () -> ORDER.replace(order, new Changes(List.of(new LineEdit(1L, "PEN", 2), new LineEdit(null, "HAT", null)))));
          }
          static String heldKeepsItsOwn() {
            return ORDER.update(order(), new Changes(List.of(new LineEdit(1L, null, null), new LineEdit(null, "HAT", 4)))).toString();
          }
          static String orElse() {
            return ORDER_ONE.update(order(), new Changes(List.of(new LineEdit(null, "HAT", null)))).toString();
          }
          static String placed() {
            return refused(new Order(), () -> PLACE.map(new Changes(List.of(new LineEdit(null, "HAT", null)))));
          }
        }
        """
      )
    );
    final var reason = "a value is needed here (Line.quantity is an int); nothing was written";
    for (final var column : List.of(columns.runtime, columns.generated)) {
      final var path = column == columns.runtime ? "runtime" : "generated";
      assertEquals(
        "lines[1].quantity: " + reason + " [1:PENx2]",
        ApplyColumns.run(column, "whole.Mappers", "update"),
        path
      );
      assertEquals(
        "lines[1].quantity: " + reason + " [1:PENx2]",
        ApplyColumns.run(column, "whole.Mappers", "replace"),
        path
      );
      assertEquals("[1:PENx2, null:HATx4]", ApplyColumns.run(column, "whole.Mappers", "heldKeepsItsOwn"), path);
      assertEquals("[1:PENx2, null:HATx1]", ApplyColumns.run(column, "whole.Mappers", "orElse"), path);
      assertEquals("lines[0].quantity: " + reason + " []", ApplyColumns.run(column, "whole.Mappers", "placed"), path);
    }
  }

  @Test
  @DisplayName("what the generated mapper cannot repeat is refused by the processor alone, naming what to write")
  void unrepeatableWordsAreRefused() {
    final var refusals = new TreeMap<String, String>();
    refusals.put(
      ".set(Receipt::customerName).from(Order::getCustomer, Customer::name, Texts.day::format)",
      "OrderMappers.RECEIPT: from for Receipt::customerName calls Texts.day::format, a method of Texts.day, which is" +
        " not a static final field, so the generated mapper cannot call it on the same object"
    );
    refusals.put(
      ".set(Receipt::customerName).from(Order::getCustomer, Customer::name).orElse(Texts.later())",
      "OrderMappers.RECEIPT: orElse(Texts.later()) for Receipt::customerName is given a supplier that is no method" +
        " reference, and may be a lambda, which a native image cannot read"
    );
    for (final var refusal : refusals.entrySet()) {
      final var compiled = compile(
        """
        package shop;
        import static io.github.eschizoid.telescope.Telescope.map;
        import io.github.eschizoid.telescope.conversion.Mapper;
        public interface OrderMappers {
          Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
              WORD
              .set(Receipt::total).from(Order::total);
        }
        """.replace("WORD", refusal.getKey()),
        TEXTS
      );
      final var errors = errors(compiled);
      assertEquals(1, errors.size(), () -> refusal.getKey() + ": " + errors);
      assertEquals(refusal.getValue(), errors.getFirst().lines().findFirst().orElseThrow(), refusal.getKey());
    }
    // A value made in place is read from the field holding the chain, which a private field
    // forbids.
    final var hidden = compile(
      """
      package shop;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public class OrderMappers {
        private static final Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
            .set(Receipt::customerName).from(Order::getCustomer, Customer::name)
            .set(Receipt::total).to(new java.math.BigDecimal("1.00"));
      }
      """
    );
    assertEquals(
      List.of(
        "OrderMappers.RECEIPT: to(new java.math.BigDecimal(\"1.00\")) for Receipt::total is made where the mapper is" +
          " declared, and the generated mapper reads it from RECEIPT, which is private\n  Make RECEIPT" +
          " package-private, or hold the value in a static final field and write to(VALUE)"
      ),
      errors(hidden)
        .stream()
        .map(e -> e.replace("\n  ", "\n"))
        .toList()
    );
  }

  /** A source with one value and a list of a pair another chain maps. */
  private static final List<JavaFileObject> NESTED = List.of(
    ProcessorHarness.source(
      "shop.Src",
      "package shop; public record Src(String name, Inner single, java.util.List<Inner> many) {}"
    ),
    ProcessorHarness.source(
      "shop.Inner",
      "package shop; public record Inner(String a) { public String shout() { return a.toUpperCase(); } }"
    ),
    ProcessorHarness.source("shop.InnerDto", "package shop; public record InnerDto(String a) {}"),
    ProcessorHarness.source(
      "shop.T",
      "package shop; public record T(String name, InnerDto single, java.util.List<InnerDto> many) {}"
    )
  );

  private static ProcessorHarness.Compilation compileNested(final String body) {
    final var sources = new ArrayList<>(NESTED);
    sources.add(
      ProcessorHarness.source(
        "shop.M",
        """
          package shop;
          import static io.github.eschizoid.telescope.Telescope.map;
          import io.github.eschizoid.telescope.conversion.Mapper;
          public interface M {
            Mapper<Inner, InnerDto> INNER = map(Inner.class).to(InnerDto.class).set(InnerDto::a).from(Inner::shout);
          """ +
          body +
          "}\n"
      )
    );
    return ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
  }

  @Test
  @DisplayName("a pair names cannot fill on their own is offered the mappers that map it, and no mapper by name")
  void noMapperByNameWhereNamesFillNothing() {
    final var withoutEach = MAPPERS.replace("      .each(Order::getItems, ITEM)\n", "");
    assertFalse(withoutEach.equals(MAPPERS), "the each is taken out");
    final var refused = compile(withoutEach);
    assertEquals(
      List.of(
        "OrderMappers.ORDER cannot choose how to fill items: OrderMappers.ITEM also maps CartItem to Item, and ORDER" +
          " does not name it\n" +
          "\n" +
          "    Checkout.items  List<CartItem>\n" +
          "    Order.items     List<Item>\n" +
          "\n" +
          "    Write  .each(Order::getItems, ITEM)"
      ),
      errors(refused)
        .stream()
        .map(e -> e.replace("\n  ", "\n"))
        .toList()
    );
    // What the refusal offers, written as offered, builds.
    final var offered = compile(MAPPERS);
    assertTrue(offered.success(), offered::errorMessages);
  }

  @Test
  @DisplayName("a chain reaching by name a pair another chain maps is refused, showing the word that names it")
  void otherMapperIsRefused() {
    final var compiled = compileNested("  Mapper<Src, T> PLAIN = map(Src.class).to(T.class);\n");
    assertEquals(
      List.of(
        "M.PLAIN cannot choose how to fill single: M.INNER also maps Inner to InnerDto, and PLAIN does not name it\n" +
          "\n" +
          "    Src.single  Inner\n" +
          "    T.single    InnerDto\n" +
          "\n" +
          "    Write  .set(T::single).from(Src::single, INNER)\n" +
          "    or     .set(T::single).from(Src::single, INNER_DTO)                             a second mapper that only" +
          " matches names\n" +
          "    with   Mapper<Inner, InnerDto> INNER_DTO = map(Inner.class).to(InnerDto.class)"
      ),
      errors(compiled)
        .stream()
        .map(e -> e.replace("\n  ", "\n"))
        .toList()
    );
    final var collection = compileNested(
      "  Mapper<Src, T> PLAIN = map(Src.class).to(T.class).set(T::single).from(Src::single, INNER);\n"
    );
    assertEquals(
      List.of(
        "M.PLAIN cannot choose how to fill many: M.INNER also maps Inner to InnerDto, and PLAIN does not name it\n" +
          "\n" +
          "    Src.many  List<Inner>\n" +
          "    T.many    List<InnerDto>\n" +
          "\n" +
          "    Write  .each(T::many, INNER)\n" +
          "    or     .each(T::many, INNER_DTO)                                                a second mapper that only" +
          " matches names\n" +
          "    with   Mapper<Inner, InnerDto> INNER_DTO = map(Inner.class).to(InnerDto.class)"
      ),
      errors(collection)
        .stream()
        .map(e -> e.replace("\n  ", "\n"))
        .toList()
    );
    final var named = compileNested(
      "  Mapper<Src, T> PLAIN = map(Src.class).to(T.class).set(T::single).from(Src::single, INNER)" +
        ".each(T::many, INNER);\n"
    );
    assertTrue(named.success(), named::errorMessages);
  }

  @Test
  @DisplayName(
    "every pair another mapper maps is refused in one compile, the mapper named with its class where it lives elsewhere"
  )
  void everyUnnamedPairIsRefused() {
    final var sources = new ArrayList<>(NESTED);
    sources.add(ProcessorHarness.source("shop.Other", "package shop; public record Other(String b) {}"));
    sources.add(ProcessorHarness.source("shop.OtherDto", "package shop; public record OtherDto(String b) {}"));
    sources.add(ProcessorHarness.source("shop.Pair", "package shop; public record Pair(Inner inner, Other other) {}"));
    sources.add(
      ProcessorHarness.source("shop.PairDto", "package shop; public record PairDto(InnerDto inner, OtherDto other) {}")
    );
    sources.add(
      ProcessorHarness.source(
        "shop.LibMappers",
        """
        package shop;
        import static io.github.eschizoid.telescope.Telescope.map;
        import io.github.eschizoid.telescope.conversion.Mapper;
        public interface LibMappers {
          Mapper<Inner, InnerDto> INNER = map(Inner.class).to(InnerDto.class);
          Mapper<Other, OtherDto> OTHER = map(Other.class).to(OtherDto.class);
        }
        """
      )
    );
    sources.add(
      ProcessorHarness.source(
        "shop.M",
        """
        package shop;
        import static io.github.eschizoid.telescope.Telescope.map;
        import io.github.eschizoid.telescope.conversion.Mapper;
        public interface M {
          Mapper<Pair, PairDto> PAIR = map(Pair.class).to(PairDto.class);
        }
        """
      )
    );
    final var compiled = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
    assertEquals(
      List.of(
        "M.PAIR cannot choose how to fill inner: LibMappers.INNER also maps Inner to InnerDto, and PAIR does not" +
          " name it\n" +
          "\n" +
          "    Pair.inner     Inner\n" +
          "    PairDto.inner  InnerDto\n" +
          "\n" +
          "    Write  .set(PairDto::inner).from(Pair::inner, LibMappers.INNER)\n" +
          "    or     .set(PairDto::inner).from(Pair::inner, INNER_DTO)                        a second mapper that only" +
          " matches names\n" +
          "    with   Mapper<Inner, InnerDto> INNER_DTO = map(Inner.class).to(InnerDto.class)",
        "M.PAIR cannot choose how to fill other: LibMappers.OTHER also maps Other to OtherDto, and PAIR does not" +
          " name it\n" +
          "\n" +
          "    Pair.other     Other\n" +
          "    PairDto.other  OtherDto\n" +
          "\n" +
          "    Write  .set(PairDto::other).from(Pair::other, LibMappers.OTHER)\n" +
          "    or     .set(PairDto::other).from(Pair::other, OTHER_DTO)                        a second mapper that only" +
          " matches names\n" +
          "    with   Mapper<Other, OtherDto> OTHER_DTO = map(Other.class).to(OtherDto.class)"
      ),
      errors(compiled)
        .stream()
        .map(e -> e.replace("\n  ", "\n"))
        .toList()
    );
  }

  @Test
  @DisplayName("a chain over a recursive type converts its own pair below it through itself, and is not refused")
  void recursivePairIsTheChainsOwn() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      ProcessorHarness.source(
        "shop.Node",
        "package shop; public record Node(String name, java.util.List<Node> kids, Node parent) {}"
      ),
      ProcessorHarness.source(
        "shop.NodeDto",
        "package shop; public record NodeDto(String name, java.util.List<NodeDto> kids, NodeDto parent) {}"
      ),
      ProcessorHarness.source(
        "shop.M",
        """
        package shop;
        import static io.github.eschizoid.telescope.Telescope.map;
        import io.github.eschizoid.telescope.conversion.Mapper;
        public interface M {
          Mapper<Node, NodeDto> NODE = map(Node.class).to(NodeDto.class);
        }
        """
      )
    );
    assertTrue(compiled.success(), compiled::errorMessages);
    assertTrue(compiled.generated().containsKey("shop.M_NODE"));
  }

  @Test
  @DisplayName(
    "a chain's sealed pairing leaves a @Bridge field reaching the same sealed pair as it is without the chain"
  )
  void sealedPairingStaysWithTheChain() {
    final var model = List.of(
      ProcessorHarness.source("shop.Pay", "package shop; public sealed interface Pay permits Card, Cash {}"),
      ProcessorHarness.source("shop.Card", "package shop; public record Card(String number) implements Pay {}"),
      ProcessorHarness.source("shop.Cash", "package shop; public record Cash(String currency) implements Pay {}"),
      ProcessorHarness.source(
        "shop.Shown",
        "package shop; public sealed interface Shown permits CardShown, CashShown {}"
      ),
      ProcessorHarness.source(
        "shop.CardShown",
        "package shop; public record CardShown(String number) implements Shown {}"
      ),
      ProcessorHarness.source(
        "shop.CashShown",
        "package shop; public record CashShown(String currency) implements Shown {}"
      ),
      ProcessorHarness.source("shop.Order", "package shop; public record Order(String id, Pay pay) {}"),
      ProcessorHarness.source("shop.Receipt", "package shop; public record Receipt(String id, Shown pay) {}"),
      ProcessorHarness.source("shop.Wallet", "package shop; public record Wallet(Pay pay) {}"),
      ProcessorHarness.source("shop.WalletView", "package shop; public record WalletView(Shown pay) {}")
    );
    final Function<String, List<String>> refusals = chain -> {
      final var sources = new ArrayList<>(model);
      sources.add(
        ProcessorHarness.source(
          "shop.M",
          """
            package shop;
            import static io.github.eschizoid.telescope.Telescope.map;
            import io.github.eschizoid.telescope.Telescope;
            import io.github.eschizoid.telescope.annotations.Bridge;
            import io.github.eschizoid.telescope.conversion.Mapper;
            public interface M {
              @Bridge Mapper<Wallet, WalletView> W = Telescope.mapperForward(Wallet.class, WalletView.class);
            """ +
            chain +
            "}\n"
        )
      );
      return errors(
        ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), sources.toArray(JavaFileObject[]::new))
      );
    };
    final var without = refusals.apply("");
    assertFalse(without.isEmpty());
    assertEquals(without, refusals.apply("  Mapper<Order, Receipt> R = map(Order.class).to(Receipt.class);\n"));
  }

  @Test
  @DisplayName("a class's own map method starts no chain, whatever its field")
  void ownMapIsLeftAlone() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      ProcessorHarness.source("shop.A", "package shop; public record A(String name) {}"),
      ProcessorHarness.source("shop.B", "package shop; public record B(String name) {}"),
      ProcessorHarness.source(
        "shop.Own",
        """
        package shop;
        import io.github.eschizoid.telescope.conversion.Mapper;
        import io.github.eschizoid.telescope.Telescope;
        public class Own {
          public static final class From<X> {
            @SuppressWarnings({ "unchecked", "rawtypes" })
            public <Y> Mapper<X, Y> to(Class<Y> y) { return Telescope.mapperForward((Class<X>) (Class) A.class, y); }
          }
          static <X> From<X> map(Class<X> x) { return new From<>(); }
          public final Mapper<A, B> inst = map(A.class).to(B.class);
          public static Mapper<A, B> nonFinal = map(A.class).to(B.class);
        }
        """
      )
    );
    assertTrue(compiled.success(), compiled::errorMessages);
    assertTrue(
      compiled
        .diagnostics()
        .stream()
        .noneMatch(d -> d.getKind() == Diagnostic.Kind.WARNING),
      compiled::errorMessages
    );
  }

  @Test
  @DisplayName(
    "a chain in parentheses, cast, or held as a MapChain is read; one in a static block or an instance field is warned on"
  )
  void chainFormsAreReadOrWarned() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      ProcessorHarness.source("shop.A", "package shop; public record A(String name) {}"),
      ProcessorHarness.source("shop.B1", "package shop; public record B1(String name) {}"),
      ProcessorHarness.source("shop.B2", "package shop; public record B2(String name) {}"),
      ProcessorHarness.source("shop.B3", "package shop; public record B3(String name) {}"),
      ProcessorHarness.source("shop.B4", "package shop; public record B4(String name) {}"),
      ProcessorHarness.source("shop.B5", "package shop; public record B5(String name) {}"),
      ProcessorHarness.source(
        "shop.Forms",
        """
        package shop;
        import static io.github.eschizoid.telescope.Telescope.map;
        import io.github.eschizoid.telescope.MapChain;
        import io.github.eschizoid.telescope.conversion.Mapper;
        public class Forms {
          public static final Mapper<A, B1> PAREN = (map(A.class).to(B1.class));
          public static final Mapper<A, B2> CAST = (Mapper<A, B2>) map(A.class).to(B2.class);
          public static final MapChain<A, B3> TYPED = map(A.class).to(B3.class);
          public static final Mapper<A, B4> STATIC;
          static { STATIC = map(A.class).to(B4.class); }
          public final Mapper<A, B5> inst = map(A.class).to(B5.class);
        }
        """
      )
    );
    assertTrue(compiled.success(), compiled::errorMessages);
    for (final var bridge : List.of("shop.Forms_PAREN", "shop.Forms_CAST", "shop.Forms_TYPED")) {
      assertTrue(compiled.generated().containsKey(bridge), () -> bridge + " in " + compiled.generated().keySet());
    }
    assertFalse(compiled.generated().containsKey("shop.Forms_STATIC"));
    assertFalse(compiled.generated().containsKey("shop.Forms_inst"));
    final var warnings = new ArrayList<String>();
    for (final var diagnostic : compiled.diagnostics()) {
      if (diagnostic.getKind() == Diagnostic.Kind.WARNING) warnings.add(
        diagnostic.getMessage(Locale.ROOT).replace("\n  ", "\n")
      );
    }
    assertTrue(
      warnings.contains(
        "Forms.STATIC: the processor reads a mapper written as the field's initializer, and this one is assigned in a" +
          " static block, so no code is generated for it and it works out each conversion as it runs, which is" +
          " slower\n  Write map(...).to(...) as the initializer of STATIC"
      ),
      () -> String.join("\n", warnings)
    );
    assertTrue(
      warnings.contains(
        "Forms.inst: a mapper held by a field that is not static final gets no generated code, so it works out each" +
          " conversion as it runs, which is slower\n  Declare inst static final"
      ),
      () -> String.join("\n", warnings)
    );
  }

  /**
   * The sources {@code @Bridge} fields and classes generate, and the errors, of a compilation of
   * {@code sources}: every generated source but a chain's.
   */
  private static Map<String, Object> oldStyle(final List<JavaFileObject> sources) {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
    final var generated = new TreeMap<String, String>();
    for (final var entry : compiled.generated().entrySet()) {
      if (!entry.getKey().contains("_")) {
        generated.put(entry.getKey(), entry.getValue());
      }
    }
    return Map.of("generated", generated, "errors", errors(compiled));
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = { "two-way", "nested", "sealed" })
  @DisplayName(
    "a @Bridge field generates the same sources, with the same refusals, whether or not a chain is in the build"
  )
  void bridgeOutputIsUnchangedByAChain(final String model) {
    final var sources = new ArrayList<JavaFileObject>();
    final String chain;
    switch (model) {
      case "two-way" -> {
        sources.add(ProcessorHarness.source("t.A", "package t; public record A(String name) {}"));
        sources.add(ProcessorHarness.source("t.B", "package t; public record B(String name) {}"));
        sources.add(ProcessorHarness.source("t.O", "package t; public record O(A a, java.util.List<A> all) {}"));
        sources.add(ProcessorHarness.source("t.P", "package t; public record P(B a, java.util.List<B> all) {}"));
        sources.add(
          ProcessorHarness.source(
            "t.Old",
            "package t; import io.github.eschizoid.telescope.annotations.Bridge;" +
              " import io.github.eschizoid.telescope.conversion.TwoWayMapper; import static io.github.eschizoid.telescope.Telescope.mapper;" +
              " public interface Old { @Bridge TwoWayMapper<O, P> TWO_WAY = mapper(O.class, P.class); }"
          )
        );
        chain =
          "package t; import static io.github.eschizoid.telescope.Telescope.map;" +
          " import io.github.eschizoid.telescope.conversion.Mapper;" +
          " public interface Chains { Mapper<A, B> ITEM = map(A.class).to(B.class);" +
          " Mapper<O, P> WHOLE = map(O.class).to(P.class).set(P::a).from(O::a, ITEM).each(P::all, ITEM); }";
      }
      case "nested" -> {
        sources.add(ProcessorHarness.source("t.Inner", "package t; public record Inner(String a) {}"));
        sources.add(ProcessorHarness.source("t.InnerDto", "package t; public record InnerDto(String a) {}"));
        sources.add(ProcessorHarness.source("t.Src", "package t; public record Src(String name, Inner single) {}"));
        sources.add(ProcessorHarness.source("t.T", "package t; public record T(String name, InnerDto single) {}"));
        sources.add(
          ProcessorHarness.source(
            "t.Old",
            "package t; import io.github.eschizoid.telescope.annotations.Bridge;" +
              " import io.github.eschizoid.telescope.conversion.Mapper; import io.github.eschizoid.telescope.Telescope;" +
              " public interface Old { @Bridge Mapper<Inner, InnerDto> INNER =" +
              " Telescope.mapperForward(Inner.class, InnerDto.class);" +
              " @Bridge Mapper<Src, T> PLAIN = Telescope.mapperForward(Src.class, T.class); }"
          )
        );
        chain =
          "package t; import static io.github.eschizoid.telescope.Telescope.map;" +
          " import io.github.eschizoid.telescope.conversion.Mapper;" +
          " public interface Chains { Mapper<Src, T> VIEW = map(Src.class).to(T.class); }";
      }
      default -> {
        sources.add(ProcessorHarness.source("t.Pay", "package t; public sealed interface Pay permits Card, Cash {}"));
        sources.add(
          ProcessorHarness.source("t.Card", "package t; public record Card(String number) implements Pay {}")
        );
        sources.add(
          ProcessorHarness.source("t.Cash", "package t; public record Cash(String currency) implements Pay {}")
        );
        sources.add(
          ProcessorHarness.source("t.Shown", "package t; public sealed interface Shown permits CardShown, CashShown {}")
        );
        sources.add(
          ProcessorHarness.source(
            "t.CardShown",
            "package t; public record CardShown(String number) implements Shown {}"
          )
        );
        sources.add(
          ProcessorHarness.source(
            "t.CashShown",
            "package t; public record CashShown(String currency) implements Shown {}"
          )
        );
        sources.add(ProcessorHarness.source("t.Wallet", "package t; public record Wallet(Pay pay) {}"));
        sources.add(ProcessorHarness.source("t.WalletView", "package t; public record WalletView(Shown pay) {}"));
        sources.add(
          ProcessorHarness.source(
            "t.Old",
            "package t; import io.github.eschizoid.telescope.annotations.Bridge;" +
              " import io.github.eschizoid.telescope.conversion.Mapper; import io.github.eschizoid.telescope.Telescope;" +
              " public interface Old { @Bridge Mapper<Wallet, WalletView> W =" +
              " Telescope.mapperForward(Wallet.class, WalletView.class); }"
          )
        );
        chain =
          "package t; import static io.github.eschizoid.telescope.Telescope.map;" +
          " import io.github.eschizoid.telescope.conversion.Mapper;" +
          " public interface Chains { Mapper<Wallet, WalletView> VIEW = map(Wallet.class).to(WalletView.class); }";
      }
    }
    final var without = oldStyle(sources);
    final var with = new ArrayList<>(sources);
    with.add(ProcessorHarness.source("t.Chains", chain));
    assertEquals(without, oldStyle(with));
  }

  // ---------------------------------------------------------------- enum constants

  /** A status and its view, an order holding them, and the mappers {@code mappers} declares. */
  private static ProcessorHarness.Compilation enums(final String mappers) {
    return ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), enumSources(mappers));
  }

  private static JavaFileObject[] enumSources(final String mappers) {
    return new JavaFileObject[] {
      ProcessorHarness.source("e.Status", "package e; public enum Status { NEW, PAID, ARCHIVED, DELETED }"),
      ProcessorHarness.source("e.StatusView", "package e; public enum StatusView { NEW, PAID, CLOSED }"),
      ProcessorHarness.source(
        "e.Order",
        "package e; public record Order(String number, Status status, java.util.Optional<Status> maybe) {}"
      ),
      ProcessorHarness.source(
        "e.OrderView",
        "package e; public record OrderView(String number, StatusView status, java.util.Optional<StatusView> maybe) {}"
      ),
      ProcessorHarness.source(
        "e.Same",
        "package e; public record Same(Status status, java.util.Map<String, Status> byCode) {}"
      ),
      ProcessorHarness.source(
        "e.SameView",
        "package e; public record SameView(Status status, java.util.Map<String, Status> byCode) {}"
      ),
      ProcessorHarness.source(
        "e.OrderMappers",
        "package e;\n" +
          "import static io.github.eschizoid.telescope.Telescope.map;\n" +
          "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "public interface OrderMappers {\n" +
          mappers +
          "}\n"
      ),
    };
  }

  private static final String STATUS = """
      Mapper<Status, StatusView> STATUS = map(Status.class).to(StatusView.class)
          .set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED);
    """;

  @Test
  @DisplayName("the generated mapper of a chain between two enums is one switch, refusing a constant it never saw")
  void enumChainIsOneSwitch() {
    final var compiled = enums(STATUS);
    assertTrue(compiled.success(), compiled::errorMessages);
    final var bridge = compiled.generated().get("e.OrderMappers_STATUS");
    final var forward = bridge.substring(
      bridge.indexOf("public static e.StatusView forward"),
      bridge.indexOf("\n  }\n", bridge.indexOf("public static e.StatusView forward")) + 4
    );
    assertEquals(
      List.of(
        "public static e.StatusView forward(final e.Status s) {",
        "if (s == null) return null;",
        "return switch (s) {",
        "case NEW -> e.StatusView.NEW;",
        "case PAID -> e.StatusView.PAID;",
        "case ARCHIVED -> e.StatusView.CLOSED;",
        "case DELETED -> e.StatusView.CLOSED;",
        "default -> throw new IllegalArgumentException(\"OrderMappers.STATUS: Status.\" + s.name() + \" came after" +
          " this mapper was generated, so nothing says what it becomes\\n  Compile OrderMappers again, so the build" +
          " says what \" + s.name() + \" becomes\");",
        "};",
        "}"
      ),
      forward
        .lines()
        .map(String::strip)
        .filter(line -> !line.isEmpty())
        .toList()
    );
    assertTrue(bridge.contains("Generated by telescope-codegen for the mapper OrderMappers.STATUS."), bridge);
  }

  @Test
  @DisplayName("a constant the source enum gains after its mapper was generated is refused, naming it and the field")
  void constantAddedLaterIsRefused() throws ReflectiveOperationException {
    final var compiled = enums(STATUS);
    assertTrue(compiled.success(), compiled::errorMessages);
    // The enum compiled again with one constant more, as a later build of its own module would.
    final var grown = ProcessorHarness.compileFully(
      List.of(),
      List.of(),
      ProcessorHarness.source("e.Status", "package e; public enum Status { NEW, PAID, ARCHIVED, DELETED, REFUNDED }")
    );
    assertTrue(grown.success(), grown::errorMessages);
    final var classes = new HashMap<>(compiled.classes());
    classes.putAll(grown.classes());
    final var loader = new ClassLoader(MapChainProcessorTest.class.getClassLoader()) {
      @Override
      protected Class<?> findClass(final String name) throws ClassNotFoundException {
        final var bytes = classes.get(name);
        if (bytes == null) throw new ClassNotFoundException(name);
        return defineClass(name, bytes, 0, bytes.length);
      }
    };
    final var status = loader.loadClass("e.Status");
    final var forward = loader.loadClass("e.OrderMappers_STATUS").getMethod("forward", status);
    assertEquals("CLOSED", forward.invoke(null, status.getEnumConstants()[3]).toString());
    final var refused = assertThrows(InvocationTargetException.class, () ->
      forward.invoke(null, status.getEnumConstants()[4])
    );
    assertInstanceOf(IllegalArgumentException.class, refused.getCause());
    assertEquals(
      "OrderMappers.STATUS: Status.REFUNDED came after this mapper was generated, so nothing says what it becomes\n" +
        "  Compile OrderMappers again, so the build says what REFUNDED becomes",
      refused.getCause().getMessage()
    );
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = { "set", "from" })
  @DisplayName("a constant not written as one is refused by the processor, which writes each constant into the switch")
  void constantNotWrittenAsOneIsRefused(final String word) throws ReflectiveOperationException {
    final var mappers = word.equals("set")
      ? """
          StatusView CLOSING = StatusView.CLOSED;
          Mapper<Status, StatusView> STATUS = map(Status.class).to(StatusView.class)
              .set(CLOSING).from(Status.ARCHIVED, Status.DELETED);
        """
      : """
          Mapper<Status, StatusView> STATUS = map(Status.class).to(StatusView.class)
              .set(StatusView.CLOSED).from(Status.ARCHIVED, Status.valueOf("DELETED"));
        """;
    final var owed = word.equals("set")
      ? "OrderMappers.STATUS: set(CLOSING) names no constant of StatusView as written, so the generated switch" +
        " cannot name it\n  Write the constant itself, as set(StatusView.NEW)"
      : "OrderMappers.STATUS: from(Status.valueOf(\"DELETED\")) names no constant of Status as written, so the" +
        " generated switch cannot name it\n  Write the constant itself, as from(Status.NEW)";
    assertEquals(
      List.of(owed),
      errors(enums(mappers))
        .stream()
        .map(e -> e.replace("\n  ", "\n"))
        .toList()
    );
    // The runtime path reads the value it is handed, so the same chain runs there.
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), enumSources(mappers));
    assertTrue(plain.success(), plain::errorMessages);
    final var loader = new ClassLoader(MapChainProcessorTest.class.getClassLoader()) {
      @Override
      protected Class<?> findClass(final String name) throws ClassNotFoundException {
        final var bytes = plain.classes().get(name);
        if (bytes == null) throw new ClassNotFoundException(name);
        return defineClass(name, bytes, 0, bytes.length);
      }
    };
    @SuppressWarnings("unchecked")
    final var mapper = (Mapper<Object, Object>) loader.loadClass("e.OrderMappers").getField("STATUS").get(null);
    assertEquals("CLOSED", mapper.map(loader.loadClass("e.Status").getEnumConstants()[3]).toString());
  }

  @Test
  @DisplayName("a chain converting by name an enum pair another chain maps, where a word could name it, is refused")
  void enumPairAnotherChainMapsIsRefused() {
    final var compiled = enums(STATUS + "Mapper<Order, OrderView> VIEW = map(Order.class).to(OrderView.class);\n");
    assertEquals(
      List.of(
        "OrderMappers.VIEW cannot choose how to fill status: OrderMappers.STATUS also maps Status to StatusView, and" +
          " VIEW does not name it\n" +
          "\n" +
          "    Order.status      Status\n" +
          "    OrderView.status  StatusView\n" +
          "\n" +
          "    Write  .set(OrderView::status).from(Order::status, STATUS)"
      ),
      errors(compiled)
        .stream()
        .map(e -> e.replace("\n  ", "\n"))
        .toList()
    );
  }

  @Test
  @DisplayName(
    "an enum of one type on both sides, which a chain of the same class maps to itself, is refused until a word names" +
      " the chain or copies it, and a copying word hands it across"
  )
  void sameEnumMappedBesideIsNamedOrCopied() {
    final var refused = enums(
      STATUS +
        "Mapper<Status, Status> TIDY = map(Status.class).to(Status.class)" +
        ".set(Status.ARCHIVED).from(Status.DELETED);\n" +
        "Mapper<Same, SameView> SAME = map(Same.class).to(SameView.class);\n"
    );
    assertFalse(refused.success());
    assertTrue(
      refused
        .errorMessages()
        .contains("OrderMappers.SAME: Same.status is copied as it is, though TIDY maps Status to Status"),
      refused::errorMessages
    );
    final var copied = enums(
      STATUS +
        "Mapper<Status, Status> TIDY = map(Status.class).to(Status.class)" +
        ".set(Status.ARCHIVED).from(Status.DELETED);\n" +
        "Mapper<Same, SameView> SAME = map(Same.class).to(SameView.class).set(SameView::status).from(Same::status).set(SameView::byCode).from(Same::byCode);\n"
    );
    assertTrue(copied.success(), copied::errorMessages);
    final var same = copied.generated().get("e.OrderMappers_SAME");
    assertFalse(same.contains("OrderMappers_TIDY"), same);
    final var named = enums(
      STATUS +
        "Mapper<Status, Status> TIDY = map(Status.class).to(Status.class)" +
        ".set(Status.ARCHIVED).from(Status.DELETED);\n" +
        "Mapper<Same, SameView> SAME = map(Same.class).to(SameView.class)" +
        ".set(SameView::status).from(Same::status, TIDY).each(SameView::byCode, TIDY);\n"
    );
    assertTrue(named.success(), named::errorMessages);
    assertTrue(named.generated().get("e.OrderMappers_SAME").contains("OrderMappers_TIDY"));
    final var sources = new ArrayList<>(
      List.of(enumSources(STATUS + "Mapper<Same, SameView> SAME = map(Same.class).to(SameView.class);\n"))
    );
    sources.add(
      ProcessorHarness.source(
        "e.Others",
        "package e;\nimport static io.github.eschizoid.telescope.Telescope.map;\nimport io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "public interface Others {\n  Mapper<Status, Status> TIDY = map(Status.class).to(Status.class)" +
          ".set(Status.ARCHIVED).from(Status.DELETED);\n}\n"
      )
    );
    final var elsewhere = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
    assertTrue(elsewhere.success(), elsewhere::errorMessages);
    assertFalse(elsewhere.generated().get("e.OrderMappers_SAME").contains("Others_TIDY"));
  }

  @Test
  @DisplayName("a processor that asks for every type names no annotation beside it, which javac warns on")
  void noProcessorAsksForEveryTypeAndForAnAnnotation() {
    final var mixed = ServiceLoader.load(Processor.class)
      .stream()
      .map(ServiceLoader.Provider::get)
      .filter(processor -> processor.getClass().getPackageName().startsWith("io.github.eschizoid.telescope"))
      .filter(processor -> processor.getSupportedAnnotationTypes().contains("*"))
      .filter(processor -> processor.getSupportedAnnotationTypes().size() > 1)
      .map(processor -> processor.getClass().getSimpleName())
      .toList();
    assertEquals(List.of(), mixed);
  }
}
