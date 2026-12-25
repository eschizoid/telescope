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
 * {@code explain()} of a mapper of {@code map} and {@code mapAll} and an updater of {@code apply},
 * compiled with the processor and without it: the same lines on both paths but for the first, which
 * says how the mapper runs.
 */
class ExplainTest {

  private static int compilations;

  private static String model(final String pkg, final String mappers, final String types) {
    return (
      "package " +
      pkg +
      ";\nimport static io.github.eschizoid.telescope.Telescope.*;\n" +
      "import io.github.eschizoid.telescope.conversion.*;\nimport java.util.*;\nimport java.time.*;\n" +
      "import java.math.BigDecimal;\n" +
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
      processed ? List.<Processor>of(new BridgeProcessor(), new MapperVerifierProcessor()) : List.of(),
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
   * The text of {@code field}'s explanation with the processor, after checking that without it the
   * same lines follow a first line saying it runs at run time, but for each of {@code lambdas},
   * whose text only the generated code holds, and whose reads only the processor sees.
   */
  private static String bothPaths(final String mappers, final String types, final String field, final String... lambdas)
    throws IOException {
    final var generated = explained(mappers, types, true, null, field);
    final var runtime = explained(mappers, types, false, null, field);
    final var generatedText = generated.text(0);
    final var runtimeText = runtime.text(0);
    var generatedSaid = generatedText;
    for (final var lambda : lambdas) generatedSaid = generatedSaid.replace(lambda, "a lambda");
    final var runtimeSaid = runtimeText
      .replace(", unless a lambda reads it", "")
      .replace(", unless a lambda reads them", "");
    assertTrue(generated.explanations().getFirst().generated(), generatedText);
    assertFalse(runtime.explanations().getFirst().generated(), runtimeText);
    final var generatedLines = generatedSaid.lines().toList();
    final var runtimeLines = runtimeSaid.lines().toList();
    assertTrue(generatedLines.getFirst().contains("  generated code, shop.M_" + field), generatedText);
    assertTrue(
      runtimeLines.getFirst().contains("  at run time: telescope-codegen did not compile shop.M"),
      runtimeText
    );
    assertEquals(
      String.join("\n", withoutRuns(generatedLines)),
      String.join("\n", withoutRuns(runtimeLines)),
      "the two paths say the same but for how they run"
    );
    return generatedText;
  }

  /** {@code lines}, each header cut after the pair it names, which says how the mapper runs. */
  private static List<String> withoutRuns(final List<String> lines) {
    final var cut = new ArrayList<String>(lines.size());
    for (final var line : lines) {
      final var at = line.indexOf("  generated code, ");
      final var runtime = line.indexOf("  at run time: ");
      cut.add(at >= 0 ? line.substring(0, at) : runtime >= 0 ? line.substring(0, runtime) : line);
    }
    return cut;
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
  @DisplayName(
    "a mapper says each property's word as written, what maps by name, a named mapper below, and what nobody reads"
  )
  void receipt() throws IOException {
    assertEquals(
      """
      M.RECEIPT  Order → Receipt  generated code, shop.M_RECEIPT
        number        by name
        customerName  set(Receipt::customerName).from(Order::customer, Customer::name).orElse("walk-in")
        day           set(Receipt::day).from(Order::placedOn, LocalDate::parse)
        shop          set(Receipt::shop).to("Pens & Co")
        label         set(Receipt::label).from(o -> o.number() + "/" + o.lines().size())
        lines         each(Receipt::lines, M.LINE)
                        M.LINE  Line → LineView  generated code, shop.M_LINE
                          sku       by name
                          quantity  by name
        not read      Order.internalNote""",
      bothPaths(RECEIPT, RECEIPT_TYPES, "RECEIPT", "o -> o.number() + \"/\" + o.lines().size()")
    );
    assertTrue(
      explained(RECEIPT, RECEIPT_TYPES, false, null, "RECEIPT")
        .text(0)
        .contains(
          "  label         set(Receipt::label).from(a lambda)\n" +
            "  lines" +
            " ".repeat(9) +
            "each(Receipt::lines, M.LINE)"
        )
    );
  }

  @Test
  @DisplayName("generated() says which code runs, and unread() lists the places nothing reads, below the source")
  void report() throws IOException {
    final var generated = explained(RECEIPT, RECEIPT_TYPES, true, null, "RECEIPT").explanations().getFirst();
    final var runtime = explained(RECEIPT, RECEIPT_TYPES, false, null, "RECEIPT").explanations().getFirst();
    assertTrue(generated.generated());
    assertFalse(runtime.generated());
    assertEquals(List.of("internalNote"), generated.unread());
    assertEquals(List.of("internalNote"), runtime.unread());
  }

  @Test
  @DisplayName("the processor sees what a lambda reads, which the runtime path says it cannot")
  void lambdaReads() throws IOException {
    final var mappers =
      "Mapper<Order, Receipt> X = map(Order.class).to(Receipt.class)" +
      ".set(Receipt::label).from(o -> o.note() + o.number());";
    final var types =
      "record Order(String number, String note, String code) {}\nrecord Receipt(String number, String label) {}";
    assertEquals(List.of("code"), explained(mappers, types, true, null, "X").explanations().getFirst().unread());
    assertEquals(
      "M.X  Order → Receipt  at run time: telescope-codegen did not compile shop.M\n" +
        "  number    by name\n" +
        "  label     set(Receipt::label).from(a lambda)\n" +
        "  not read  Order.code, Order.note, unless a lambda reads them",
      explained(mappers, types, false, null, "X").text(0)
    );
  }

  @Test
  @DisplayName("an explanation holds no value a conversion was given")
  void noValues() throws IOException {
    final var run = explained(
      RECEIPT,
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
      "RECEIPT"
    );
    assertFalse(run.text(0).contains("secret"), run.text(0));
    assertFalse(run.text(0).contains("Ada"), run.text(0));
  }

  /** The canonical constructor of the record {@code name} beside {@code m}, made callable. */
  private static Constructor<?> constructor(final Class<?> m, final String name) throws ReflectiveOperationException {
    final var constructor = m.getClassLoader().loadClass(m.getPackageName() + "." + name).getDeclaredConstructors()[0];
    constructor.setAccessible(true);
    return constructor;
  }

  @Test
  @DisplayName("objects mapped by name are shown property by property at every depth, with each conversion")
  void nested() throws IOException {
    assertEquals(
      """
      M.X  Order → OrderView  generated code, shop.M_X
        number    by name
        parcels   by name, int → String
        customer  by name, Customer → CustomerView
                    name     by name
                    address  by name, Address → AddressView
                               city  by name
                               zip   by name, Integer → String
        tags      by name, List<String> → Set<String>
        lines     by name, List<Line> → List<LineView>
                    sku  by name
        byCode    by name, Map<String, Line> → Map<String, LineView>
                    sku  by name
        note      by name, Optional<Line> → LineView
                    sku  by name""",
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
        "X"
      )
    );
  }

  @Test
  @DisplayName("a class that contains itself is named once below itself and not followed again")
  void cyclic() throws IOException {
    assertEquals(
      """
      M.X  Tree → TreeView  generated code, shop.M_X
        root  by name, Node → NodeView
                name      by name
                children  by name, List<Node> → List<NodeView>
                            Node → NodeView  as above""",
      bothPaths(
        "Mapper<Tree, TreeView> X = map(Tree.class).to(TreeView.class);",
        "record Node(String name, List<Node> children) {}\nrecord NodeView(String name, List<NodeView> children) {}\n" +
          "record Tree(Node root) {}\nrecord TreeView(NodeView root) {}",
        "X"
      )
    );
    assertEquals(
      """
      M.X  Node → NodeView  generated code, shop.M_X
        name      by name
        children  by name, List<Node> → List<NodeView>
                    Node → NodeView  as above""",
      bothPaths(
        "Mapper<Node, NodeView> X = map(Node.class).to(NodeView.class);",
        "record Node(String name, List<Node> children) {}\nrecord NodeView(String name, List<NodeView> children) {}",
        "X"
      )
    );
  }

  private static final String PAYMENTS =
    "sealed interface Payment permits Card, PayPal {}\nrecord Card(String number) implements Payment {}\n" +
    "record PayPal(String email) implements Payment {}\n" +
    "sealed interface PaymentView permits CardView, PayPalView {}\n" +
    "record CardView(String number) implements PaymentView {}\n" +
    "record PayPalView(String email) implements PaymentView {}\n";

  @Test
  @DisplayName("two sealed interfaces show each case and the case it becomes, with its properties below")
  void sealed() throws IOException {
    assertEquals(
      """
      M.X  Order → OrderView  generated code, shop.M_X
        payment  by name, Payment → PaymentView
                   Card → CardView
                     number  by name
                   PayPal → PayPalView
                     email  by name""",
      bothPaths(
        "Mapper<Order, OrderView> X = map(Order.class).to(OrderView.class);",
        PAYMENTS + "record Order(Payment payment) {}\nrecord OrderView(PaymentView payment) {}",
        "X"
      )
    );
    // A chain whose own pair is two sealed interfaces runs on the runtime path.
    assertEquals(
      """
      M.X  Payment → PaymentView  at run time: telescope-codegen did not compile shop.M
        Card → CardView
          number  by name
        PayPal → PayPalView
          email  by name""",
      explained(
        "Mapper<Payment, PaymentView> X = map(Payment.class).to(PaymentView.class);",
        PAYMENTS,
        false,
        null,
        "X"
      ).text(0)
    );
  }

  @Test
  @DisplayName("a bean built through its builder lists its properties in the order the class declares them")
  void builder() throws IOException {
    assertEquals(
      """
      M.X  Order → OrderView  generated code, shop.M_X
        zone    by name
        number  set(OrderView::getNumber).from(Order::id)
        amount  by name""",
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
        "X"
      )
    );
  }

  @Test
  @DisplayName("a mapper a from names is shown below the word, with what it reads, and an orElse as written")
  void named() throws IOException {
    assertEquals(
      """
      M.X  Order → OrderView  generated code, shop.M_X
        status    set(OrderView::status).from(Order::customer, M.CUSTOMER).orElse(Status.UNKNOWN)
                    M.CUSTOMER  Customer → Status  generated code, shop.M_CUSTOMER
                      UNKNOWN  by name
                      KNOWN    by name
        buyer     set(OrderView::buyer).from(M.BUYER)
                    M.BUYER  Order → Buyer  generated code, shop.M_BUYER
                      name      by name
                      not read  Order.customer, Order.note
        not read  Order.note""",
      bothPaths(
        "Mapper<Customer, Status> CUSTOMER = map(Customer.class).to(Status.class);\n" +
          "Mapper<Order, Buyer> BUYER = map(Order.class).to(Buyer.class);\n" +
          "Mapper<Order, OrderView> X = map(Order.class).to(OrderView.class)\n" +
          "  .set(OrderView::status).from(Order::customer, CUSTOMER).orElse(Status.UNKNOWN)\n" +
          "  .set(OrderView::buyer).from(BUYER);",
        "enum Customer { UNKNOWN, KNOWN }\nenum Status { UNKNOWN, KNOWN }\n" +
          "record Order(Customer customer, String name, String note) {}\nrecord Buyer(String name) {}\n" +
          "record OrderView(Status status, Buyer buyer) {}",
        "X"
      )
    );
  }

  @Test
  @DisplayName("an enum mapper shows each constant made, the word naming it or by name")
  void constants() throws IOException {
    assertEquals(
      """
      M.X  Status → StatusView  generated code, shop.M_X
        OPEN    by name
        CLOSED  set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED)""",
      bothPaths(
        "Mapper<Status, StatusView> X = map(Status.class).to(StatusView.class)\n" +
          "  .set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED);",
        "enum Status { OPEN, CLOSED, ARCHIVED, DELETED }\nenum StatusView { OPEN, CLOSED, LOST }",
        "X"
      )
    );
  }

  @Test
  @DisplayName("a mapAll says what its except names as not read")
  void mapAll() throws IOException {
    final var text = bothPaths(
      "Mapper<Signup, Account> X = mapAll(Signup.class).to(Account.class).except(Signup::captcha);",
      "record Signup(String email, String captcha) {}\nrecord Account(String email) {}",
      "X"
    );
    assertEquals(
      """
      M.X  Signup → Account  generated code, shop.M_X
        email     by name
        not read  Signup.captcha""",
      text
    );
  }

  private static final String SERVICE_TYPES =
    "class Catalog { public BigDecimal price(Item item) { return BigDecimal.ONE; } }\n" +
    "record Item(String sku) {}\nrecord Priced(String sku, BigDecimal price) {}";

  private static final String SERVICE =
    "Mapper<Item, Priced> X = map(Item.class).to(Priced.class)" +
    ".set(Priced::price).using(Catalog::price).orElse(BigDecimal.ZERO);\n";

  @Test
  @DisplayName("a mapper calling a bean says whether the bean is bound, and nothing else apart")
  void bean() throws IOException {
    final var expected = """
      M.X  Item → Priced  generated code, shop.M_X
        sku    by name
        price  set(Priced::price).using(Catalog::price).orElse(0), no Catalog bound""";
    assertEquals(expected, bothPaths(SERVICE, SERVICE_TYPES, "X"));
    for (final var processed : List.of(true, false)) {
      final var bound = explained(
        SERVICE + "static Mapper<Item, Priced> bound() { return X.with(new Catalog()); }",
        SERVICE_TYPES,
        processed,
        null,
        "X"
      );
      try {
        final var m = bound.loader().loadClass(bound.pkg() + ".M");
        final var copy = (Mapper<?, ?>) m.getMethod("bound").invoke(null);
        assertEquals(
          withoutRuns(bound.text(0).replace("no Catalog bound", "Catalog bound").lines().toList()),
          withoutRuns(copy.explain().toString().replace(bound.pkg() + ".", "shop.").lines().toList())
        );
        assertEquals(processed, copy.explain().generated());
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
  @DisplayName("an updater says its matching, protect, except, setOnce and what is never written")
  void updater() throws IOException {
    final var mappers =
      "Updater<ItemChange, Item> ITEM_CHANGE = apply(ItemChange.class).to(Item.class)\n" +
      "  .matching(Item::getSku)\n  .setOnce(Item::getPrice).to(BigDecimal.TEN);\n" +
      "Updater<OrderChanges, Order> X = apply(OrderChanges.class).to(Order.class)\n" +
      "  .each(Order::getItems, ITEM_CHANGE)\n  .protect(Order::getMargin)\n  .except(OrderChanges::version);";
    assertEquals(
      """
      M.X  OrderChanges → Order  generated code, shop.M_X
        items          each(Order::getItems, M.ITEM_CHANGE)
                         M.ITEM_CHANGE  ItemChange → Item  generated code, shop.M_ITEM_CHANGE
                           sku       matching(Item::getSku)
                           quantity  by name
                           price     setOnce(Item::getPrice).to(10)
        margin         protect(Order::getMargin)
        note           by name
        not read       OrderChanges.version
        never written  number, customer""",
      bothPaths(mappers, UPDATER_TYPES, "X")
    );
    final var unread = explained(mappers, UPDATER_TYPES, true, null, "X").explanations().getFirst().unread();
    assertEquals(List.of("version"), unread);
  }

  /** The processors of one compilation, or none; a processor serves one compilation. */
  private static List<Processor> processors(final boolean processed) {
    return processed ? List.of(new BridgeProcessor(), new MapperVerifierProcessor()) : List.of();
  }

  @Test
  @DisplayName("a mapper of a library, compiled apart, is shown below the word naming it")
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
          (processed
              ? "M.X  Order → Receipt  generated code, shop.M_X\n"
              : "M.X  Order → Receipt  at run time: telescope-codegen did not compile shop.M\n") +
            "  lines  each(Receipt::lines, Lines.LINE)\n" +
            "           Lines.LINE  Line → LineView  " +
            (processed
              ? "generated code, lib.Lines_LINE\n"
              : "at run time: telescope-codegen did not compile lib.Lines\n") +
            "             sku  by name",
          text
        );
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    }
  }
}
