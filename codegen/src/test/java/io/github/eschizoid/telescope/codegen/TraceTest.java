package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import javax.annotation.processing.Processor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@code trace(value)} of a dozen mappers, each over a value that fills, empties, refuses or fails
 * something, compiled with the processor and without it: each text whole, the same on both paths.
 */
class TraceTest {

  private static int compilations;

  private static final String TYPES = """
        package PKG;
        import java.util.*;
        import java.time.*;
        import java.math.BigDecimal;

        record Customer(String name, String email) {}
        record Line(String sku, int quantity) {}
        record LineView(String sku, int quantity) {}
        record Order(String number, Customer customer, String placedOn, List<Line> lines, String internalNote) {}
        record Receipt(String number, String customerName, LocalDate day, String shop, String label, List<LineView> lines) {}

        // through with a same-name sibling
        record Inner(String v, String w) {}
        record InnerView(String v) {}
        record S2(Inner a, Inner b) {}
        record T2(InnerView b, InnerView c) {}

        // conversion by name
        record Ship(int parcels, long weight, Integer count, String status, Kind kind) {}
        record ShipView(String parcels, long weight, int count, Kind2 status, String kind) {}
        enum Kind { A, B }
        enum Kind2 { A, B }

        // nested containers
        record Addr(String city, String zip) {}
        record AddrView(String city) {}
        record Ln(String sku, int quantity) {}
        record LnView(String sku) {}
        record Deep(Optional<Addr> home, List<List<Ln>> grid, Map<String, Ln> byKey, Addr work, Set<Addr> others) {}
        record DeepView(AddrView home, List<List<LnView>> grid, Map<String, LnView> byKey, Optional<AddrView> work, List<AddrView> others) {}

        // cycle
        record Category(String name, List<Category> children, Category parent) {}
        record CategoryView(String name, List<CategoryView> children, CategoryView parent) {}

        // sealed
        sealed interface Payment permits Card, PayPal {}
        record Card(String number) implements Payment {}
        record PayPal(String email) implements Payment {}
        sealed interface PaymentView permits CardView, PayPalView {}
        record CardView(String number) implements PaymentView {}
        record PayPalView(String email) implements PaymentView {}
        record Paid(String id, Payment payment) {}
        record PaidView(String id, PaymentView payment) {}

        // enum
        enum Status { NEW, PAID, CLOSED, ARCHIVED, DELETED }
        enum StatusView { NEW, PAID, CLOSED }

        // whole source to a mapper
        record Row(String first, String last, String code, String secretNote) {}
        record Name(String first, String last) {}
        record Person(Name name, String code) {}
    """;

  private static final String BEANS = """
        package PKG;
        import java.math.BigDecimal;
        import java.util.*;

        class Base { private String id; public String getId() { return id; } public void setId(String id) { this.id = id; } }
        class Child extends Base { private String name; public String getName() { return name; } public void setName(String n) { name = n; }
          public String getDisplay() { return getId() + ":" + name; } }
        class ChildView { private String display; private String name; private String id;
          public String getName() { return name; } public void setName(String n) { name = n; }
          public String getId() { return id; } public void setId(String i) { id = i; }
          public String getDisplay() { return display; } public void setDisplay(String d) { display = d; } }
        // derived getter on target, no setter
        class Derived { private String first; private String last;
          public String getFirst() { return first; } public void setFirst(String f) { first = f; }
          public String getLast() { return last; } public void setLast(String l) { last = l; }
          public String getFull() { return first + " " + last; } }
        record FullSrc(String first, String last, String full) {}
        // builder target
        final class Built { private final String a; private final int b;
          private Built(String a, int b) { this.a = a; this.b = b; }
          public String getA() { return a; } public int getB() { return b; }
          public static Builder builder() { return new Builder(); }
          public static final class Builder { private String a; private int b;
            public Builder a(String a) { this.a = a; return this; } public Builder b(int b) { this.b = b; return this; }
            public Built build() { return new Built(a, b); } } }
        record BuiltSrc(String a, String b) {}

        class Catalog { static int calls; public BigDecimal price(CartItem item) { return BigDecimal.ONE; } }
        record CartItem(String sku, int quantity) {}
        class Item { private String sku; private int quantity; private BigDecimal price;
          public String getSku() { return sku; } public void setSku(String s) { sku = s; }
          public int getQuantity() { return quantity; } public void setQuantity(int q) { quantity = q; }
          public BigDecimal getPrice() { return price; } public void setPrice(BigDecimal p) { price = p; } }

        // updater models
        class OItem { private String sku; private Integer quantity; private BigDecimal price; private String note;
          public String getSku() { return sku; } public void setSku(String s) { sku = s; }
          public Integer getQuantity() { return quantity; } public void setQuantity(Integer q) { quantity = q; }
          public BigDecimal getPrice() { return price; } public void setPrice(BigDecimal p) { price = p; }
          public String getNote() { return note; } public void setNote(String n) { note = n; } }
        class OShip { private String city;
          public String getCity() { return city; } public void setCity(String s) { city = s; } }
        class OOrder { private String number; private String customer; private BigDecimal margin; private List<OItem> items = new ArrayList<>(); private OShip shipTo; private String channel;
          public String getNumber() { return number; } public void setNumber(String s) { number = s; }
          public String getCustomer() { return customer; } public void setCustomer(String s) { customer = s; }
          public BigDecimal getMargin() { return margin; } public void setMargin(BigDecimal s) { margin = s; }
          public List<OItem> getItems() { return items; } public void setItems(List<OItem> s) { items = s; }
          public OShip getShipTo() { return shipTo; } public void setShipTo(OShip s) { shipTo = s; }
          public String getChannel() { return channel; } public void setChannel(String s) { channel = s; } }
        record ItemChange(String sku, Integer quantity, String comment) {}
        record ShipChange(String city) {}
        record OrderChanges(List<ItemChange> items, ShipChange shipTo, String customer, String ref) {}
    """;

  private static final String FORMATS = """
        package PKG;
        import java.time.format.DateTimeFormatter;
        public final class Formats {
          public static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
          public static String up(String s) { return s.toUpperCase(); }
        }
    """;

  private static final String MAPPERS = """
        package PKG;
        import static io.github.eschizoid.telescope.Telescope.*;
        import io.github.eschizoid.telescope.conversion.*;
        import java.util.*;
        import java.time.*;
        import java.math.BigDecimal;

        public interface M {
          Mapper<Line, LineView> LINE = map(Line.class).to(LineView.class);
          Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
              .set(Receipt::customerName).from(Order::customer, Customer::name).orElse("walk-in")
              .set(Receipt::day).from(Order::placedOn, LocalDate::parse)
              .set(Receipt::shop).to("Pens & Co")
              .set(Receipt::label).from(o -> o.number() + "/" + o.lines().size())
              .each(Receipt::lines, LINE);
          Mapper<Inner, InnerView> INNER = map(Inner.class).to(InnerView.class);
          Mapper<S2, T2> THROUGH = map(S2.class).to(T2.class).set(T2::c).from(S2::b, INNER).set(T2::b).from(S2::a, INNER);
          Mapper<Ship, ShipView> SHIP = map(Ship.class).to(ShipView.class);
          Mapper<Deep, DeepView> DEEP = map(Deep.class).to(DeepView.class);
          Mapper<Category, CategoryView> MENU = map(Category.class).to(CategoryView.class);
          Mapper<Paid, PaidView> PAID = map(Paid.class).to(PaidView.class);
          Mapper<Payment, PaymentView> PAYMENT = map(Payment.class).to(PaymentView.class);
          Mapper<Status, StatusView> STATUS = map(Status.class).to(StatusView.class).set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED);
          Mapper<Child, ChildView> CHILD = map(Child.class).to(ChildView.class);
          Mapper<BuiltSrc, Built> BUILT = map(BuiltSrc.class).to(Built.class).set(Built::getB).from(BuiltSrc::b, Integer::parseInt);
          Mapper<Customer, Customer> SELF = map(Customer.class).to(Customer.class);
          Mapper<CartItem, Item> ITEM = map(CartItem.class).to(Item.class).set(Item::getPrice).using(Catalog::price);
          Mapper<Row, Name> NAME = map(Row.class).to(Name.class);
          Mapper<Row, Person> PERSON = map(Row.class).to(Person.class).set(Person::name).from(NAME);
          Mapper<Row, Person> PERSON2 = mapAll(Row.class).to(Person.class).set(Person::name).from(r -> new Name(r.first(), r.last())).except(Row::secretNote);
          Mapper<Order, Receipt> FMT = map(Order.class).to(Receipt.class)
              .set(Receipt::customerName).from(Order::customer, Customer::name, Formats::up)
              .set(Receipt::day).from(Order::placedOn, Formats.DAY::parse, LocalDate::from)
              .set(Receipt::shop).to(null)
              .set(Receipt::label).from(Order::internalNote).orElse("none\\n\\"x\\"")
              .each(Receipt::lines, LINE);
          Updater<ItemChange, OItem> ITEM_CHANGE = apply(ItemChange.class).to(OItem.class)
              .matching(OItem::getSku)
              .setOnce(OItem::getNote).from(ItemChange::comment)
              .protect(OItem::getPrice);
          Updater<OrderChanges, OOrder> ORDER_CHANGES = apply(OrderChanges.class).to(OOrder.class)
              .each(OOrder::getItems, ITEM_CHANGE)
              .protect(OOrder::getMargin)
              .except(OrderChanges::ref);
        }
    """;

  private static final String RUN = """
        package PKG;
        import static io.github.eschizoid.telescope.Telescope.map;
        import java.util.*;

        public final class Run {
          public static Map<String, String> traces() {
            final var traces = new LinkedHashMap<String, String>();
            traces.put("LINE", M.LINE.trace(new Line("PEN", 2)).toString());
            traces.put("RECEIPT", M.RECEIPT.trace(new Order("SO-1", null, "2026-12-24", List.of(new Line("PEN", 2)), "secret note")).toString());
            traces.put("RECEIPT bad date", M.RECEIPT.trace(new Order("SO-2", new Customer("Ann", "a@x"), "soon", List.of(), "n")).toString());
            traces.put("THROUGH", M.THROUGH.trace(new S2(new Inner("a1", "a2"), new Inner("b1", "b2"))).toString());
            traces.put("SHIP", M.SHIP.trace(new Ship(3, 9L, 4, "B", Kind.A)).toString());
            traces.put("SHIP null count", M.SHIP.trace(new Ship(3, 9L, null, "B", Kind.A)).toString());
            traces.put("DEEP", M.DEEP.trace(new Deep(Optional.of(new Addr("Rome", "001")), List.of(List.of(new Ln("X", 1))), Map.of("k", new Ln("Y", 2)), new Addr("Oslo", "02"), Set.of(new Addr("Lima", "3")))).toString());
            traces.put("MENU", M.MENU.trace(new Category("root", List.of(new Category("kid", List.of(), null)), null)).toString());
            traces.put("PAID", M.PAID.trace(new Paid("p1", new PayPal("me@x"))).toString());
            traces.put("PAYMENT", M.PAYMENT.trace(new Card("4111")).toString());
            traces.put("CHILD", M.CHILD.trace(child()).toString());
            traces.put("BUILT", M.BUILT.trace(new BuiltSrc("aa", "7")).toString());
            traces.put("SELF", M.SELF.trace(new Customer("Bo", "b@x")).toString());
            traces.put("ITEM bound", M.ITEM.with(new Catalog()).trace(new CartItem("PEN", 1)).toString());
            traces.put("PERSON", M.PERSON.trace(new Row("Ann", "Lee", "C1", "hidden")).toString());
            traces.put("FMT", M.FMT.trace(new Order("SO-3", new Customer("zed", "z@x"), "24/12/2026", List.of(), null)).toString());
            return traces;
          }

          public static String unbound() {
            return M.ITEM.trace(new CartItem("PEN", 1)).toString();
          }

          public static String status() {
            return M.STATUS.check(Status.DELETED) + "\\n" + M.STATUS.trace(Status.DELETED);
          }

          enum Src { X, Y, Z }

          enum Tgt { X, Y }

          public static List<String> unplaced() {
            final var mapper = map(Src.class).to(Tgt.class);
            final var said = new ArrayList<String>();
            for (final Runnable call : List.<Runnable>of(() -> mapper.map(Src.Z), () -> mapper.check(Src.Z))) {
              try {
                call.run();
                said.add("no refusal");
              } catch (final RuntimeException e) {
                said.add(e.getClass().getSimpleName() + ": " + e.getMessage());
              }
            }
            return said;
          }

          static Child child() {
            final var c = new Child();
            c.setId("7");
            c.setName("Kit");
            return c;
          }
        }
    """;

  /** What each run traces, as both paths print it. */
  private static final Map<String, String> EXPECTED = Map.ofEntries(
    Map.entry(
      "LINE",
      """
      M.LINE made a LineView

        FIELD     VALUE  COMES FROM
      ✓ sku       "PEN"  Line.sku
      ✓ quantity  2      Line.quantity"""
    ),
    Map.entry(
      "RECEIPT",
      """
      M.RECEIPT made a Receipt

        FIELD              VALUE        COMES FROM
      ✓ number             "SO-1"       Order.number
      ✓ customerName       "walk-in"    Order.customer is missing, so the default
      ✓ day                2026-12-24   Order.placedOn, read by LocalDate::parse
      ✓ shop               "Pens & Co"  always
      ✓ label              "SO-1/1"     a lambda
      ✓ lines[0].sku       "PEN"        Order.lines[0].sku
      ✓ lines[0].quantity  2            Order.lines[0].quantity"""
    ),
    Map.entry(
      "RECEIPT bad date",
      """
      M.RECEIPT could not make a Receipt: placedOn (not a date)

        FIELD         VALUE        COMES FROM
      ✓ number        "SO-2"       Order.number
      ✓ customerName  "Ann"        Order.customer.name
      ✗ day           -            Order.placedOn is "soon", not a date
      ✓ shop          "Pens & Co"  always
      ✓ label         "SO-2/0"     a lambda
      ✓ lines         []           Order.lines, by LINE"""
    ),
    Map.entry(
      "THROUGH",
      """
      M.THROUGH made a T2

        FIELD  VALUE  COMES FROM
      ✓ b.v    "a1"   S2.a.v
      ✓ c.v    "b1"   S2.b.v"""
    ),
    Map.entry(
      "SHIP",
      """
      M.SHIP made a ShipView

        FIELD    VALUE  COMES FROM
      ✓ parcels  "3"    Ship.parcels
      ✓ weight   9      Ship.weight
      ✓ count    4      Ship.count
      ✓ status   B      Ship.status
      ✓ kind     "A"    Ship.kind"""
    ),
    Map.entry(
      "SHIP null count",
      """
      M.SHIP could not make a ShipView: count (a value is needed here)

        FIELD    VALUE  COMES FROM
      ✓ parcels  "3"    Ship.parcels
      ✓ weight   9      Ship.weight
      ✗ count    -      Ship.count is missing, a value is needed here
      ✓ status   B      Ship.status
      ✓ kind     "A"    Ship.kind"""
    ),
    Map.entry(
      "DEEP",
      """
      M.DEEP made a DeepView

        FIELD           VALUE   COMES FROM
      ✓ home.city       "Rome"  Deep.home.city
      ✓ grid[0][0].sku  "X"     Deep.grid[0][0].sku
      ✓ byKey[k].sku    "Y"     Deep.byKey[k].sku
      ✓ work.city       "Oslo"  Deep.work.city
      ✓ others[0].city  "Lima"  Deep.others[0].city"""
    ),
    Map.entry(
      "MENU",
      """
      M.MENU made a CategoryView

        FIELD                 VALUE   COMES FROM
      ✓ name                  "root"  Category.name
      ✓ children[0].name      "kid"   Category.children[0].name
      ✓ children[0].children  []      Category.children[0].children
      – children[0].parent    -       Category.children[0].parent is missing
      – parent                -       Category.parent is missing"""
    ),
    Map.entry(
      "PAID",
      """
      M.PAID made a PaidView

        FIELD          VALUE   COMES FROM
      ✓ id             "p1"    Paid.id
      ✓ payment.email  "me@x"  Paid.payment.email"""
    ),
    Map.entry(
      "PAYMENT",
      """
      M.PAYMENT made a PaymentView

        FIELD   VALUE   COMES FROM
      ✓ number  "4111"  Card.number"""
    ),
    Map.entry(
      "CHILD",
      """
      M.CHILD made a ChildView

        FIELD    VALUE    COMES FROM
      ✓ display  "7:Kit"  Child.display
      ✓ name     "Kit"    Child.name
      ✓ id       "7"      Child.id"""
    ),
    Map.entry(
      "BUILT",
      """
      M.BUILT made a Built

        FIELD  VALUE  COMES FROM
      ✓ a      "aa"   BuiltSrc.a
      ✓ b      7      BuiltSrc.b, read by Integer::parseInt"""
    ),
    Map.entry(
      "SELF",
      """
      M.SELF made a Customer

        FIELD  VALUE  COMES FROM
      ✓ name   "Bo"   Customer.name
      ✓ email  "b@x"  Customer.email"""
    ),
    Map.entry(
      "ITEM bound",
      """
      M.ITEM made an Item

        FIELD     VALUE  COMES FROM
      ✓ sku       "PEN"  CartItem.sku
      ✓ quantity  1      CartItem.quantity
      ✓ price     1      Catalog.price"""
    ),
    Map.entry(
      "PERSON",
      """
      M.PERSON made a Person

        FIELD  VALUE                      COMES FROM
      ✓ name   Name[first=Ann, last=Lee]  the whole Row, by NAME
      ✓ code   "C1"                       Row.code"""
    ),
    Map.entry(
      "FMT",
      """
      M.FMT made a Receipt

        FIELD         VALUE          COMES FROM
      ✓ number        "SO-3"         Order.number
      ✓ customerName  "ZED"          Order.customer.name, written by Formats::up
      ✓ day           2026-12-24     Order.placedOn, read by a DateTimeFormatter's parse, then LocalDate::from
      – shop          -              nothing, left empty on purpose
      ✓ label         "none\\n\\"x\\""  Order.internalNote is missing, so the default
      ✓ lines         []             Order.lines, by LINE"""
    )
  );

  /** The model compiled into a package of its own, with the telescope processor or without it. */
  private static Model compiled(final boolean processed) throws IOException {
    final var pkg = "tr" + ++compilations;
    final List<Processor> processors = processed
      ? List.of(new BridgeProcessor(), new MapperVerifierProcessor())
      : List.of();
    final var compiled = ProcessorHarness.compileFully(
      processors,
      List.of("-parameters"),
      ProcessorHarness.source(pkg + ".Types", TYPES.replace("PKG", pkg)),
      ProcessorHarness.source(pkg + ".Beans", BEANS.replace("PKG", pkg)),
      ProcessorHarness.source(pkg + ".Formats", FORMATS.replace("PKG", pkg)),
      ProcessorHarness.source(pkg + ".M", MAPPERS.replace("PKG", pkg)),
      ProcessorHarness.source(pkg + ".Run", RUN.replace("PKG", pkg))
    );
    assertTrue(compiled.success(), () -> compiled.diagnostics().toString());
    final var dir = Files.createTempDirectory("trace");
    for (final var e : compiled.classes().entrySet()) {
      final var file = dir.resolve(e.getKey().replace('.', '/') + ".class");
      Files.createDirectories(file.getParent());
      Files.write(file, e.getValue());
    }
    for (final var e : compiled.resources().entrySet()) {
      final var file = dir.resolve(e.getKey());
      Files.createDirectories(file.getParent());
      Files.writeString(file, e.getValue());
    }
    return new Model(new URLClassLoader(new URL[] { dir.toUri().toURL() }, TraceTest.class.getClassLoader()), pkg);
  }

  /** A compiled model: its loader, and the package it was compiled into. */
  private record Model(ClassLoader loader, String pkg) {
    Class<?> run() throws ClassNotFoundException {
      return loader.loadClass(pkg + ".Run");
    }
  }

  @ParameterizedTest(name = "processed: {0}")
  @ValueSource(booleans = { false, true })
  @DisplayName("each trace says what each field got, or why it got nothing, the same on both paths")
  @SuppressWarnings("unchecked")
  void traces(final boolean processed) throws Exception {
    final var traces = (Map<String, String>) compiled(processed).run().getMethod("traces").invoke(null);
    assertEquals(EXPECTED.keySet(), traces.keySet());
    for (final var name : EXPECTED.keySet()) assertEquals(EXPECTED.get(name), traces.get(name), name);
  }

  @ParameterizedTest(name = "processed: {0}")
  @ValueSource(booleans = { false, true })
  @DisplayName("an enum mapper is checked as map converts, and its trace is the constant made and its source")
  void enums(final boolean processed) throws Exception {
    final var run = compiled(processed).run();
    assertEquals(
      """
      Accepted[value=CLOSED]
      M.STATUS made a StatusView

        CONSTANT  COMES FROM
      ✓ CLOSED    Status.DELETED""",
      run.getMethod("status").invoke(null)
    );
    @SuppressWarnings("unchecked")
    final var said = (List<String>) run.getMethod("unplaced").invoke(null);
    assertEquals(said.get(0), said.get(1), "check refuses a constant with no place as map does");
    assertTrue(said.get(0).contains("nothing says what Src.Z becomes"), said::toString);
  }

  @ParameterizedTest(name = "processed: {0}")
  @ValueSource(booleans = { false, true })
  @DisplayName("a trace of a mapper whose bean is not bound is refused as check refuses it, naming the word")
  void unbound(final boolean processed) throws Exception {
    final var run = compiled(processed).run().getMethod("unbound");
    final var thrown = assertThrows(InvocationTargetException.class, () -> run.invoke(null));
    assertTrue(thrown.getCause() instanceof IllegalStateException, thrown.getCause()::toString);
    assertTrue(thrown.getCause().getMessage().contains("using(Catalog::price)"), thrown.getCause()::getMessage);
  }
}
