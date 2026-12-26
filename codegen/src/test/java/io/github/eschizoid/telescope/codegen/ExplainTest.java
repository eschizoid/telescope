package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Explanation;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.annotation.processing.Processor;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code explain()} of a mapper of {@code map} and {@code mapStrict} and an updater of {@code
 * apply}, compiled with the processor and without it, each table asserted whole on both paths: the
 * same but for how the mapper runs, what a lambda reads, and a text given to {@code to} or {@code
 * orElse}, which only the generated code holds as the source writes it.
 */
class ExplainTest {

  private static int compilations;

  /** How a mapper of a class the processor did not compile runs, as its table closes. */
  private static final String NOT_COMPILED = "at run time: telescope-codegen did not compile shop.M";

  private static String model(final String pkg, final String mappers, final String types) {
    return (
      "package " +
      pkg +
      ";\nimport static io.github.eschizoid.telescope.Telescope.*;\n" +
      "import io.github.eschizoid.telescope.conversion.*;\nimport java.util.*;\nimport java.time.*;\n" +
      "import java.time.format.DateTimeFormatter;\nimport java.math.BigDecimal;\n" +
      "public interface M {\n" +
      mappers +
      "\n}\n" +
      types
    );
  }

  /** What explaining the fields of {@code M} gives, on one path. */
  private record Explained(String pkg, List<Explanation> explanations, ClassLoader loader) {
    String text(final int field) {
      return explanations.get(field).toString().replace(pkg + ".", "shop.");
    }
  }

  /**
   * Compiles {@code mappers} into an interface {@code M} beside {@code types}, with the processor
   * or without it, then hands each field named in {@code fields} to {@code explain}, after running
   * {@code before} on the loaded interface.
   */
  private static Explained explained(
    final String mappers,
    final String types,
    final boolean processed,
    final Function<Class<?>, Object> before,
    final String... fields
  ) throws IOException {
    final var pkg = "x" + ++compilations;
    final var compiled = ProcessorHarness.compileFully(
      processors(processed),
      List.of(),
      ProcessorHarness.source(pkg + ".M", model(pkg, mappers, types))
    );
    assertTrue(compiled.success(), () -> compiled.diagnostics().toString());
    final var loader = load(compiled, null);
    try {
      final var m = loader.loadClass(pkg + ".M");
      if (before != null) before.apply(m);
      final var explanations = new ArrayList<Explanation>();
      for (final var field : fields) {
        final var value = m.getField(field).get(null);
        explanations.add(value instanceof Mapper<?, ?> mapper ? mapper.explain() : ((Updater<?, ?>) value).explain());
      }
      return new Explained(pkg, explanations, loader);
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The processors of one compilation, or none; a processor serves one compilation. */
  private static List<Processor> processors(final boolean processed) {
    return processed ? List.of(new BridgeProcessor()) : List.of();
  }

  private static URLClassLoader load(final ProcessorHarness.Compilation compiled, final Path into) throws IOException {
    final var dir = into != null ? into : Files.createTempDirectory("explain");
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
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, ExplainTest.class.getClassLoader());
  }

  /**
   * Asserts that {@code field} says {@code generated} with the processor, and without it the same
   * text with {@code RUNS AS} saying the processor did not compile it, and each pair of {@code
   * runtimeFor} replaced: a text the running program cannot hold, then what it says instead.
   */
  private static void bothPaths(
    final String mappers,
    final String types,
    final String field,
    final String generated,
    final String... runtimeFor
  ) throws IOException {
    final var withProcessor = explained(mappers, types, true, null, field);
    assertEquals(generated, withProcessor.text(0));
    assertTrue(withProcessor.explanations().getFirst().generated());
    var runtime = generated.replaceAll("(?m)^(  RUNS AS +)generated code$", "$1" + NOT_COMPILED);
    for (var i = 0; i < runtimeFor.length; i += 2) runtime = runtime.replace(runtimeFor[i], runtimeFor[i + 1]);
    final var without = explained(mappers, types, false, null, field);
    assertEquals(runtime, without.text(0));
    assertFalse(without.explanations().getFirst().generated());
  }

  private static final String RECEIPT_TYPES =
    "record Customer(String name) {}\n" +
    "record Line(String sku, int quantity) {}\n" +
    "record LineView(String sku, int quantity) {}\n" +
    "record Order(String number, Customer customer, String placedOn, List<Line> lines, String internalNote) {}\n" +
    "record Receipt(String number, String customerName, LocalDate day, String shop, String label," +
    " List<LineView> lines) {}";

  private static final String RECEIPT =
    "Mapper<Line, LineView> LINE = map(Line.class).to(LineView.class);\n" +
    "Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)\n" +
    "  .set(Receipt::customerName).from(Order::customer, Customer::name).orElse(\"walk-in\")\n" +
    "  .set(Receipt::day).from(Order::placedOn, LocalDate::parse)\n" +
    "  .set(Receipt::shop).to(\"Pens & Co\")\n" +
    "  .set(Receipt::label).from(o -> o.number() + \"/\" + o.lines().size())\n" +
    "  .each(Receipt::lines, LINE);";

  @Test
  @DisplayName("a mapper says where each field comes from, in words, a named mapper by its name, and what is not used")
  void receipt() throws IOException {
    bothPaths(
      RECEIPT,
      RECEIPT_TYPES,
      "RECEIPT",
      """
      M.RECEIPT makes a Receipt from an Order

        FIELD         COMES FROM
        number        Order.number
        customerName  Order.customer.name, or "walk-in" if missing
        day           Order.placedOn, read by LocalDate::parse
        shop          always "Pens & Co"
        label         a lambda
        lines         Order.lines, each one by LINE

        NOT USED      Order.internalNote
        RUNS AS       generated code""",
      "or \"walk-in\" if missing",
      "or a default if missing",
      "always \"Pens & Co\"",
      "always a fixed text",
      "label         a lambda",
      "label         a lambda, which cannot be seen into at run time",
      "  NOT USED      Order.internalNote",
      "  NOT SEEN      Order.internalNote, which a lambda may use"
    );
  }

  @Test
  @DisplayName("generated() says which code runs, and unread() lists only the places certainly unread")
  void report() throws IOException {
    final var generated = explained(RECEIPT, RECEIPT_TYPES, true, null, "RECEIPT").explanations().getFirst();
    final var runtime = explained(RECEIPT, RECEIPT_TYPES, false, null, "RECEIPT").explanations().getFirst();
    assertTrue(generated.generated());
    assertFalse(runtime.generated());
    assertEquals(List.of("internalNote"), generated.unread());
    assertEquals(List.of(), runtime.unread(), "a lambda the running program cannot see into may read it");
  }

  @Test
  @DisplayName("the processor sees what a lambda reads, which the runtime path says it cannot")
  void lambdaReads() throws IOException {
    bothPaths(
      "Mapper<Order, Receipt> X = map(Order.class).to(Receipt.class)" +
        ".set(Receipt::label).from(o -> o.note() + o.number());",
      "record Order(String number, String note, String code) {}\nrecord Receipt(String number, String label) {}",
      "X",
      """
      M.X makes a Receipt from an Order

        FIELD     COMES FROM
        number    Order.number
        label     a lambda

        NOT USED  Order.code
        RUNS AS   generated code""",
      "label     a lambda",
      "label     a lambda, which cannot be seen into at run time",
      "  NOT USED  Order.code",
      "  NOT SEEN  Order.code, Order.note, which a lambda may use"
    );
  }

  @Test
  @DisplayName("a place a method handed the whole source may use is said to be unseen, never unused, on both paths")
  void handedWhole() throws IOException {
    final var types =
      "record CR(String firstName, String lastName, String code) {}\nrecord CV(String greeting, String code) {}\n" +
      "final class Texts { public static String greeting(CR r) { return r.firstName() + r.lastName(); } }\n" +
      "record Cart2(String sku, String coupon) {}\n" +
      "class Itm2 { private String sku; private BigDecimal price;\n" +
      "  public String getSku() { return sku; } public void setSku(String s) { sku = s; }\n" +
      "  public BigDecimal getPrice() { return price; } public void setPrice(BigDecimal p) { price = p; } }\n" +
      "class Cat2 { public BigDecimal price(Cart2 c) { return c.coupon() == null ? BigDecimal.TEN : BigDecimal.ONE; } }";
    bothPaths(
      "Mapper<CR, CV> X = map(CR.class).to(CV.class).set(CV::greeting).from(Texts::greeting);",
      types,
      "X",
      """
      M.X makes a CV from a CR

        FIELD     COMES FROM
        greeting  Texts.greeting, handed the whole CR
        code      CR.code

        NOT SEEN  CR.firstName, CR.lastName, which Texts.greeting may use
        RUNS AS   generated code"""
    );
    bothPaths(
      "Mapper<Cart2, Itm2> Y = map(Cart2.class).to(Itm2.class).set(Itm2::getPrice).fromService(Cat2::price);",
      types,
      "Y",
      """
      M.Y makes an Itm2 from a Cart2

        FIELD     COMES FROM
        sku       Cart2.sku
        price     the Cat2 service's price, asked for each Cart2; no Cat2 handed over yet

        NOT SEEN  Cart2.coupon, which Cat2.price may use
        RUNS AS   generated code"""
    );
  }

  @Test
  @DisplayName("an explanation holds no value a conversion was given, and no text a to was given")
  void noValues() throws IOException {
    final var run = explained(
      RECEIPT +
        "\nString KEY = \"sk-live-SECRET\";\nMapper<Line, Line> KEYED = map(Line.class).to(Line.class)" +
        ".set(Line::sku).to(KEY);",
      RECEIPT_TYPES,
      false,
      m -> {
        try {
          final var order = constructor(m, "Order");
          final var made = order.newInstance(
            "SO-secret",
            constructor(m, "Customer").newInstance("Ada secret"),
            "2026-12-25",
            List.of(constructor(m, "Line").newInstance("PEN-secret", 2)),
            "secret note"
          );
          @SuppressWarnings("unchecked")
          final var mapper = (Mapper<Object, Object>) m.getField("RECEIPT").get(null);
          mapper.map(made);
          return null;
        } catch (final ReflectiveOperationException e) {
          throw new IllegalStateException(e);
        }
      },
      "RECEIPT",
      "KEYED"
    );
    assertFalse(run.text(0).contains("secret"), run.text(0));
    assertFalse(run.text(0).contains("Ada"), run.text(0));
    final var keyed = """
      M.KEYED makes a Line from a Line

        FIELD     COMES FROM
        sku       always a fixed text
        quantity  Line.quantity

        NOT USED  Line.sku
        RUNS AS   generated code""";
    assertEquals(keyed.replace("generated code", NOT_COMPILED), run.text(1));
    final var generated = explained(
      "String KEY = \"sk-live-SECRET\";\nMapper<Line, Line> KEYED = map(Line.class).to(Line.class).set(Line::sku).to(KEY);",
      RECEIPT_TYPES,
      true,
      null,
      "KEYED"
    );
    assertEquals(keyed.replace("a fixed text", "KEY"), generated.text(0));
  }

  /** The canonical constructor of the record {@code name} beside {@code m}, made callable. */
  private static Constructor<?> constructor(final Class<?> m, final String name) throws ReflectiveOperationException {
    final var constructor = m.getClassLoader().loadClass(m.getPackageName() + "." + name).getDeclaredConstructors()[0];
    constructor.setAccessible(true);
    return constructor;
  }

  @Test
  @DisplayName("a step bound to a constant is named by the constant where the class holds it, else by what it is")
  void boundSteps() throws IOException {
    bothPaths(
      "DateTimeFormatter DAY = DateTimeFormatter.ISO_LOCAL_DATE;\n" +
        "Mapper<S, T> X = map(S.class).to(T.class)" +
        ".set(T::day).from(S::day, Formats.DAY::parse, LocalDate::from)" +
        ".set(T::due).from(S::due, DAY::parse, LocalDate::from);",
      "final class Formats { static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern(\"yyyy-MM-dd\"); }\n" +
        "record S(String day, String due) {}\nrecord T(LocalDate day, LocalDate due) {}",
      "X",
      """
      M.X makes a T from an S

        FIELD    COMES FROM
        day      S.day, read by a DateTimeFormatter's parse, then LocalDate::from
        due      S.due, read by DAY::parse, then LocalDate::from

        RUNS AS  generated code"""
    );
  }

  @Test
  @DisplayName("objects that map by name are opened below their field at every depth, each conversion in words")
  void nested() throws IOException {
    bothPaths(
      "Mapper<Order, OrderView> X = map(Order.class).to(OrderView.class);",
      "record Address(String city, Integer zip) {}\nrecord AddressView(String city, String zip) {}\n" +
        "record Customer(String name, Address address) {}\n" +
        "record CustomerView(String name, AddressView address) {}\n" +
        "record Line(String sku) {}\nrecord LineView(String sku) {}\n" +
        "record Order(String number, int parcels, Customer customer, List<String> tags, List<Line> lines," +
        " Map<String, Line> byCode, Optional<Line> note) {}\n" +
        "record OrderView(String number, String parcels, CustomerView customer, Set<String> tags," +
        " List<LineView> lines, Map<String, LineView> byCode, LineView note) {}",
      "X",
      """
      M.X makes an OrderView from an Order

        FIELD      COMES FROM
        number     Order.number
        parcels    Order.parcels, an int written as text
        customer   Order.customer, field by field
          name     Customer.name
          address  Customer.address, field by field
            city   Address.city
            zip    Address.zip, an Integer written as text
        tags       Order.tags, a list into a set
        lines      Order.lines, each one field by field
          sku      Line.sku
        byCode     Order.byCode, each value field by field, keys as they are
          sku      Line.sku
        note       Order.note, nothing where the Optional is empty, field by field
          sku      Line.sku

        RUNS AS    generated code"""
    );
  }

  @Test
  @DisplayName("a class that contains itself is named once below itself and not followed again")
  void cyclic() throws IOException {
    final var types =
      "record Node(String name, List<Node> children) {}\nrecord NodeView(String name, List<NodeView> children) {}\n" +
      "record Tree(Node root) {}\nrecord TreeView(NodeView root) {}";
    bothPaths(
      "Mapper<Tree, TreeView> X = map(Tree.class).to(TreeView.class);",
      types,
      "X",
      """
      M.X makes a TreeView from a Tree

        FIELD       COMES FROM
        root        Tree.root, field by field
          name      Node.name
          children  Node.children, each one as Node above

        RUNS AS     generated code"""
    );
    bothPaths(
      "Mapper<Node, NodeView> X = map(Node.class).to(NodeView.class);",
      types,
      "X",
      """
      M.X makes a NodeView from a Node

        FIELD     COMES FROM
        name      Node.name
        children  Node.children, each one as Node above

        RUNS AS   generated code"""
    );
  }

  private static final String PAYMENTS =
    "sealed interface Payment permits Card, PayPal {}\nrecord Card(String number) implements Payment {}\n" +
    "record PayPal(String email) implements Payment {}\n" +
    "sealed interface PaymentView permits CardView, PayPalView {}\n" +
    "record CardView(String number) implements PaymentView {}\n" +
    "record PayPalView(String email) implements PaymentView {}\n";

  @Test
  @DisplayName("two sealed interfaces show each case, the case it is made of, and its fields below")
  void sealed() throws IOException {
    bothPaths(
      "Mapper<Order, OrderView> X = map(Order.class).to(OrderView.class);",
      PAYMENTS + "record Order(Payment payment) {}\nrecord OrderView(PaymentView payment) {}",
      "X",
      """
      M.X makes an OrderView from an Order

        FIELD         COMES FROM
        payment       Order.payment, case by case
          CardView    a Card, field by field
            number    Card.number
          PayPalView  a PayPal, field by field
            email     PayPal.email

        RUNS AS       generated code"""
    );
  }

  @Test
  @DisplayName("a chain whose own pair is two sealed interfaces runs its generated class, and says so")
  void sealedRoot() throws IOException {
    final var mappers = "Mapper<Payment, PaymentView> X = map(Payment.class).to(PaymentView.class);";
    final var table = """
      M.X makes a PaymentView from a Payment

        FIELD       COMES FROM
        CardView    a Card, field by field
          number    Card.number
        PayPalView  a PayPal, field by field
          email     PayPal.email

        RUNS AS     %s""";
    assertEquals(table.formatted("generated code"), explained(mappers, PAYMENTS, true, null, "X").text(0));
    assertEquals(table.formatted(NOT_COMPILED), explained(mappers, PAYMENTS, false, null, "X").text(0));
  }

  @Test
  @DisplayName("a bean built through its builder lists its fields in the order the class declares them")
  void builder() throws IOException {
    bothPaths(
      "Mapper<Order, OrderView> X = map(Order.class).to(OrderView.class)" +
        ".set(OrderView::getNumber).from(Order::id);",
      "record Order(String id, String zone, long amount) {}\n" +
        "final class OrderView {\n" +
        "  private final String zone; private final String number; private final long amount;\n" +
        "  private OrderView(Builder b) { zone = b.zone; number = b.number; amount = b.amount; }\n" +
        "  public String getZone() { return zone; }\n" +
        "  public String getNumber() { return number; }\n" +
        "  public long getAmount() { return amount; }\n" +
        "  public static Builder builder() { return new Builder(); }\n" +
        "  public static final class Builder {\n" +
        "    private String zone; private String number; private long amount;\n" +
        "    public Builder zone(String v) { zone = v; return this; }\n" +
        "    public Builder number(String v) { number = v; return this; }\n" +
        "    public Builder amount(long v) { amount = v; return this; }\n" +
        "    public OrderView build() { return new OrderView(this); }\n" +
        "  }\n" +
        "}",
      "X",
      """
      M.X makes an OrderView from an Order

        FIELD    COMES FROM
        zone     Order.zone
        number   Order.id
        amount   Order.amount

        RUNS AS  generated code"""
    );
  }

  @Test
  @DisplayName("a mapper a from names is named and not opened, with what it is handed, and an enum orElse")
  void named() throws IOException {
    bothPaths(
      "Mapper<Customer, Status> CUSTOMER = map(Customer.class).to(Status.class);\n" +
        "Mapper<Order, Buyer> BUYER = map(Order.class).to(Buyer.class);\n" +
        "Mapper<Order, OrderView> X = map(Order.class).to(OrderView.class)\n" +
        "  .set(OrderView::status).from(Order::customer, CUSTOMER).orElse(Status.UNKNOWN)\n" +
        "  .set(OrderView::buyer).from(BUYER);",
      "enum Customer { UNKNOWN, KNOWN }\nenum Status { UNKNOWN, KNOWN }\n" +
        "record Order(Customer customer, String name, String note) {}\nrecord Buyer(String name) {}\n" +
        "record OrderView(Status status, Buyer buyer) {}",
      "X",
      """
      M.X makes an OrderView from an Order

        FIELD     COMES FROM
        status    Order.customer, by CUSTOMER, or Status.UNKNOWN if missing
        buyer     the whole Order, by BUYER

        NOT USED  Order.note
        RUNS AS   generated code"""
    );
  }

  @Test
  @DisplayName("an enum mapper shows each constant made and every source constant it is made of")
  void constants() throws IOException {
    bothPaths(
      "Mapper<Status, StatusView> X = map(Status.class).to(StatusView.class)\n" +
        "  .set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED)\n" +
        "  .set(StatusView.CLOSED).from(Status.REFUNDED);",
      "enum Status { OPEN, CLOSED, ARCHIVED, DELETED, REFUNDED }\nenum StatusView { OPEN, CLOSED, LOST }",
      "X",
      """
      M.X makes a StatusView from a Status

        CONSTANT  COMES FROM
        OPEN      Status.OPEN
        CLOSED    Status.ARCHIVED, Status.DELETED, Status.REFUNDED and Status.CLOSED

        RUNS AS   generated code"""
    );
  }

  @Test
  @DisplayName("a mapStrict says what its ignoring names as ignored")
  void mapStrict() throws IOException {
    bothPaths(
      "Mapper<Signup, Account> X = mapStrict(Signup.class).to(Account.class).ignoring(Signup::captcha);",
      "record Signup(String email, String captcha) {}\nrecord Account(String email) {}",
      "X",
      """
      M.X makes an Account from a Signup

        FIELD    COMES FROM
        email    Signup.email

        IGNORED  Signup.captcha
        RUNS AS  generated code"""
    );
  }

  @Test
  @DisplayName("a mapStrict with a lambda says what its ignoring names as ignored, on both paths")
  void mapStrictWithALambda() throws IOException {
    final var mappers =
      "Mapper<Order2, Order2View> X = mapStrict(Order2.class).to(Order2View.class)" +
      ".set(Order2View::mail).from(o -> o.billing().email())" +
      ".set(Order2View::ship).from(Order2::shipping, Person::email)" +
      ".ignoring(Person::name, Order2::note);";
    final var types =
      "record Person(String name, String email) {}\n" +
      "record Order2(Person billing, Person shipping, String note) {}\n" +
      "record Order2View(String mail, String ship) {}";
    bothPaths(
      mappers,
      types,
      "X",
      """
      M.X makes an Order2View from an Order2

        FIELD    COMES FROM
        mail     a lambda
        ship     Order2.shipping.email

        IGNORED  Order2.billing.name, Order2.note, Order2.shipping.name
        RUNS AS  generated code""",
      "mail     a lambda",
      "mail     a lambda, which cannot be seen into at run time"
    );
    for (final var processed : List.of(true, false)) {
      assertEquals(
        List.of("billing.name", "note", "shipping.name"),
        explained(mappers, types, processed, null, "X").explanations().getFirst().unread()
      );
    }
  }

  private static final String SERVICE_TYPES =
    "class Catalog { public BigDecimal price(Item item) { return BigDecimal.ONE; } }\n" +
    "record Item(String sku) {}\nrecord Priced(String sku, BigDecimal price) {}";

  private static final String SERVICE =
    "Mapper<Item, Priced> X = map(Item.class).to(Priced.class)" +
    ".set(Priced::price).fromService(Catalog::price).orElse(BigDecimal.ZERO);\n" +
    "static Mapper<Item, Priced> bound() { return X.with(new Catalog()); }\n" +
    "static Mapper<Item, Priced> again() { return X.with(new Catalog()).with(new Catalog()); }";

  @Test
  @DisplayName("a mapper calling a bean says whether one is handed over, a copy bound again too")
  void bean() throws IOException {
    final var unbound = """
      M.X makes a Priced from an Item

        FIELD    COMES FROM
        sku      Item.sku
        price    the Catalog service's price, asked for each Item, or BigDecimal.ZERO if missing; no Catalog handed over yet

        RUNS AS  generated code""";
    bothPaths(SERVICE, SERVICE_TYPES, "X", unbound, "or BigDecimal.ZERO if missing", "or 0 if missing");
    for (final var processed : List.of(true, false)) {
      final var run = explained(SERVICE, SERVICE_TYPES, processed, null, "X");
      final var expected = (
        processed ? unbound : unbound.replace("generated code", NOT_COMPILED).replace("BigDecimal.ZERO", "0")
      ).replace("; no Catalog handed over yet", "");
      try {
        final var m = run.loader().loadClass(run.pkg() + ".M");
        for (final var method : List.of("bound", "again")) {
          final var copy = (Mapper<?, ?>) m.getMethod(method).invoke(null);
          assertEquals(expected, copy.explain().toString().replace(run.pkg() + ".", "shop."), method);
          assertEquals(processed, copy.explain().generated());
        }
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  private static final String UPDATER_TYPES =
    "class Item {\n" +
    "  private String sku; private int quantity; private BigDecimal price;\n" +
    "  public String getSku() { return sku; } public void setSku(String v) { sku = v; }\n" +
    "  public int getQuantity() { return quantity; } public void setQuantity(int v) { quantity = v; }\n" +
    "  public BigDecimal getPrice() { return price; } public void setPrice(BigDecimal v) { price = v; }\n" +
    "}\n" +
    "class Order {\n" +
    "  private String number; private String customer; private List<Item> items; private BigDecimal margin;\n" +
    "  private String note;\n" +
    "  public String getNumber() { return number; } public void setNumber(String v) { number = v; }\n" +
    "  public String getCustomer() { return customer; } public void setCustomer(String v) { customer = v; }\n" +
    "  public List<Item> getItems() { return items; } public void setItems(List<Item> v) { items = v; }\n" +
    "  public BigDecimal getMargin() { return margin; } public void setMargin(BigDecimal v) { margin = v; }\n" +
    "  public String getNote() { return note; } public void setNote(String v) { note = v; }\n" +
    "}\n" +
    "record ItemChange(String sku, Integer quantity) {}\n" +
    "record OrderChanges(List<ItemChange> items, String note, Long version) {}";

  @Test
  @DisplayName("an updater says its matching, protect, ignoring, setOnce and what it never changes")
  void updater() throws IOException {
    final var mappers =
      "Updater<ItemChange, Item> ITEM_CHANGE = apply(ItemChange.class).to(Item.class)\n" +
      "  .matching(Item::getSku)\n  .setOnce(Item::getPrice).to(BigDecimal.TEN);\n" +
      "Updater<OrderChanges, Order> X = apply(OrderChanges.class).to(Order.class)\n" +
      "  .each(Order::getItems, ITEM_CHANGE)\n  .protect(Order::getMargin)\n  .ignoring(OrderChanges::version);";
    bothPaths(
      mappers,
      UPDATER_TYPES,
      "X",
      """
      M.X changes an Order with an OrderChanges

        FIELD        CHANGED BY
        items        OrderChanges.items, each one by ITEM_CHANGE; items not sent stay on update
        margin       nothing, protected
        note         OrderChanges.note, if sent

        IGNORED      OrderChanges.version
        NOT CHANGED  Order.number, Order.customer
        RUNS AS      generated code"""
    );
    bothPaths(
      mappers,
      UPDATER_TYPES,
      "ITEM_CHANGE",
      """
      M.ITEM_CHANGE changes an Item with an ItemChange

        FIELD     CHANGED BY
        sku       finds the element: ItemChange.sku; an ItemChange without one makes a new one
        quantity  ItemChange.quantity, if sent
        price     always 10, for a new one only

        RUNS AS   generated code"""
    );
    assertEquals(
      List.of("version"),
      explained(mappers, UPDATER_TYPES, true, null, "X").explanations().getFirst().unread()
    );
    // An element updater with no matching makes every update refuse what is sent.
    bothPaths(
      "Updater<ItemChange, Item> PLAIN = apply(ItemChange.class).to(Item.class).protect(Item::getPrice);\n" +
        "Updater<OrderChanges, Order> Y = apply(OrderChanges.class).to(Order.class)\n" +
        "  .each(Order::getItems, PLAIN)\n  .protect(Order::getMargin)\n  .ignoring(OrderChanges::version);",
      UPDATER_TYPES,
      "Y",
      """
      M.Y changes an Order with an OrderChanges

        FIELD        CHANGED BY
        items        OrderChanges.items, each one by PLAIN; update cannot tell which held element each one sent \
      is: PLAIN has no matching; replace writes every element anew
        margin       nothing, protected
        note         OrderChanges.note, if sent

        IGNORED      OrderChanges.version
        NOT CHANGED  Order.number, Order.customer
        RUNS AS      generated code"""
    );
  }

  @Test
  @DisplayName("a mapper of a library, compiled apart, is named by its class and field")
  void library() throws IOException {
    for (final var processed : List.of(true, false)) {
      final var lib = "l" + ++compilations;
      final var library = ProcessorHarness.compileFully(
        processors(processed),
        List.of(),
        ProcessorHarness.source(
          lib + ".Lines",
          "package " +
            lib +
            ";\nimport static io.github.eschizoid.telescope.Telescope.map;\n" +
            "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
            "public interface Lines {\n  Mapper<Line, LineView> LINE = map(Line.class).to(LineView.class);\n}\n"
        ),
        ProcessorHarness.source(lib + ".Line", "package " + lib + ";\npublic record Line(String sku) {}"),
        ProcessorHarness.source(lib + ".LineView", "package " + lib + ";\npublic record LineView(String sku) {}")
      );
      assertTrue(library.success(), () -> library.diagnostics().toString());
      final var dir = Files.createTempDirectory("explain-library");
      load(library, dir).close();
      final var pkg = "x" + ++compilations;
      final List<JavaFileObject> sources = List.of(
        ProcessorHarness.source(
          pkg + ".M",
          model(
            pkg,
            "Mapper<Order, Receipt> X = map(Order.class).to(Receipt.class).each(Receipt::lines, " +
              lib +
              ".Lines.LINE);",
            "record Order(List<" + lib + ".Line> lines) {}\nrecord Receipt(List<" + lib + ".LineView> lines) {}"
          )
        )
      );
      final var app = ProcessorHarness.compileFully(
        processors(processed),
        List.of("-classpath", dir + File.pathSeparator + System.getProperty("java.class.path")),
        sources.toArray(JavaFileObject[]::new)
      );
      assertTrue(app.success(), () -> app.diagnostics().toString());
      // The library and the application each keep their own provider registrations.
      final var appDir = Files.createTempDirectory("explain-app");
      load(app, appDir).close();
      try (
        final var loader = new URLClassLoader(
          new URL[] { appDir.toUri().toURL(), dir.toUri().toURL() },
          ExplainTest.class.getClassLoader()
        )
      ) {
        final var mapper = (Mapper<?, ?>) loader.loadClass(pkg + ".M").getField("X").get(null);
        final var text = mapper.explain().toString().replace(pkg + ".", "shop.").replace(lib + ".", "lib.");
        assertEquals(
          """
          M.X makes a Receipt from an Order

            FIELD    COMES FROM
            lines    Order.lines, each one by Lines.LINE

            RUNS AS  %s""".formatted(processed ? "generated code" : NOT_COMPILED),
          text
        );
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    }
  }
}
