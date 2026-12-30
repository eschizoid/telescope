package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.shop.ReadmeTest.ROOT;
import static io.github.eschizoid.telescope.shop.ReadmeTest.SHOP;
import static io.github.eschizoid.telescope.shop.ReadmeTest.fenceAfter;
import static io.github.eschizoid.telescope.shop.ReadmeTest.replaceOnce;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.codegen.ProcessorHarness;
import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.ap.MappingProcessor;

/**
 * Every claim of the README's section on the same three mappers in MapStruct, held by compiling its
 * MapStruct block, as the README writes it, beside the shop's model with MapStruct 1.6.3's
 * processor, and the shop's own mappers, which the README's first block is, with telescope's.
 */
class SideBySideTest {

  private static final String PACKAGE = "io.github.eschizoid.telescope.shop";

  /** The shop's classes the README's MapStruct block reads and writes. */
  private static final List<String> MODEL = List.of(
    "Address",
    "AddressView",
    "Card",
    "CardView",
    "CartItem",
    "Catalog",
    "Checkout",
    "Customer",
    "Item",
    "ItemView",
    "Order",
    "PayPal",
    "PayPalView",
    "Payment",
    "PaymentView",
    "Pricing",
    "Receipt"
  );

  /** A third kind of payment, for the shop's model. */
  private static final String CASH = "package " + PACKAGE + ";\nrecord Cash(String currency) implements Payment {}\n";

  private static String readme() throws IOException {
    return Files.readString(ROOT.resolve("README.md"));
  }

  /** The README's MapStruct block. */
  private static String block() throws IOException {
    return fenceAfter(readme(), "this is the shop above in MapStruct 1.6.3, with its strict settings, giving the same");
  }

  /** The README's MapStruct block as a source of the shop's package. */
  private static JavaFileObject mapStructMapper() throws IOException {
    return ProcessorHarness.source(
      PACKAGE + ".OrderMapper",
      "package " + PACKAGE + ";\nimport org.mapstruct.*;\n" + block()
    );
  }

  /**
   * The errors MapStruct's processor reports for {@code mapper} compiled beside the shop's model,
   * with each change applied to the source of the class it is keyed by, and {@code extra} beside.
   */
  private static List<String> mapStructErrors(
    final JavaFileObject mapper,
    final Map<String, UnaryOperator<String>> changes,
    final List<JavaFileObject> extra
  ) throws IOException {
    final var sources = new ArrayList<JavaFileObject>(extra);
    sources.add(mapper);
    for (final var name : MODEL) {
      var text = Files.readString(SHOP.resolve(name + ".java"));
      if (changes.containsKey(name)) text = changes.get(name).apply(text);
      sources.add(ProcessorHarness.source(PACKAGE + "." + name, text));
    }
    final var compiled = ProcessorHarness.compileFully(
      List.<Processor>of(new MappingProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
    return compiled
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .map(d -> d.getMessage(Locale.ROOT))
      .toList();
  }

  /** The errors telescope's processor reports for the shop, with each change applied. */
  private static List<String> telescopeErrors(
    final Map<String, UnaryOperator<String>> changes,
    final List<JavaFileObject> extra
  ) throws IOException {
    return ReadmeTest.diagnostics(changes, extra, Diagnostic.Kind.ERROR);
  }

  private static String paymentWithCash(final String payment) {
    return replaceOnce(payment, "permits Card, PayPal", "permits Card, PayPal, Cash");
  }

  @Test
  @DisplayName("the same checkout gives the same receipt through the README's MapStruct block and the shop's mappers")
  void theSameCheckoutGivesTheSameReceipt() throws Exception {
    final var sources = new ArrayList<JavaFileObject>();
    sources.add(mapStructMapper());
    try (Stream<Path> files = Files.list(SHOP)) {
      for (final var file : files.filter(Files::isRegularFile).sorted().toList()) {
        final var name = file.getFileName().toString().replace(".java", "");
        // The service needs Lombok, and the shop's own OrderMapper has the block's name.
        if (name.equals("Checkouts") || name.equals("OrderMapper")) continue;
        sources.add(ProcessorHarness.source(PACKAGE + "." + name, Files.readString(file)));
      }
    }
    final var processors = new ArrayList<Processor>(ReadmeTest.processors());
    processors.add(new MappingProcessor());
    final var compiled = ProcessorHarness.compileFully(processors, List.of(), sources.toArray(JavaFileObject[]::new));
    assertThat(compiled.success()).as(compiled.errorMessages()).isTrue();
    final var dir = Files.createTempDirectory("side-by-side");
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
    try (final var loader = new ShopFirst(dir.toUri().toURL())) {
      final var mapStruct = make(loader, "OrderMapperImpl");
      // The Spring component model has the container inject the beans; here they are handed over by
      // hand.
      for (final var field : mapStruct.getClass().getDeclaredFields()) {
        field.setAccessible(true);
        if (field.get(mapStruct) == null) field.set(mapStruct, make(loader, field.getType().getSimpleName()));
      }
      final var orders = loader.loadClass(PACKAGE + ".OrderMappers");
      @SuppressWarnings("unchecked")
      final var order = ((Mapper<Object, Object>) constant(orders, "ORDER")).with(
        make(loader, "Catalog"),
        make(loader, "Pricing")
      );
      @SuppressWarnings("unchecked")
      final var receipt = (Mapper<Object, Object>) constant(orders, "RECEIPT");
      final var toOrder = mapStruct.getClass().getMethod("toOrder", loader.loadClass(PACKAGE + ".Checkout"));
      final var toReceipt = mapStruct.getClass().getMethod("toReceipt", loader.loadClass(PACKAGE + ".Order"));
      toOrder.setAccessible(true);
      toReceipt.setAccessible(true);
      var compared = 0;
      for (final var customer : new Object[] { make(loader, "Customer", "Ada Lovelace", "ada@example.com"), null }) {
        for (final var payment : List.of(make(loader, "Card", "4242"), make(loader, "PayPal", "ada@example.com"))) {
          final var checkout = make(
            loader,
            "Checkout",
            "SO-1001",
            customer,
            make(loader, "Address", "12 St James's Square", "London"),
            List.of(make(loader, "CartItem", "BAG-04", 3), make(loader, "CartItem", "PEN-01", 2)),
            payment
          );
          final var ours = receipt.map(order.map(checkout));
          final var theirs = toReceipt.invoke(mapStruct, toOrder.invoke(mapStruct, checkout));
          assertThat(ours).isEqualTo(theirs);
          compared++;
        }
      }
      assertThat(compared).isEqualTo(4);
    }
  }

  @Test
  @DisplayName("a field the receipt gains, and a third kind of payment, stop both builds")
  void bothBuildsStop() throws IOException {
    assertThat(readme().replaceAll("\\s+", " ")).contains(
      "Both stop the build when the receipt gains a field nothing fills, or a third kind of payment appears."
    );
    assertThat(mapStructErrors(mapStructMapper(), Map.of(), List.of())).isEmpty();
    final UnaryOperator<String> giftNote = receipt ->
      replaceOnce(receipt, "  BigDecimal total\n", "  BigDecimal total,\n  String giftNote\n");
    assertThat(mapStructErrors(mapStructMapper(), Map.of("Receipt", giftNote), List.of())).containsExactly(
      "Unmapped target property: \"giftNote\"."
    );
    assertThat(telescopeErrors(Map.of("Receipt", giftNote), List.of())).anySatisfy(error ->
      assertThat(error).contains("RECEIPT cannot fill giftNote: Order has no giftNote")
    );
    final var cash = List.of(ProcessorHarness.source(PACKAGE + ".Cash", CASH));
    assertThat(
      mapStructErrors(mapStructMapper(), Map.of("Payment", SideBySideTest::paymentWithCash), cash)
    ).containsExactly(
      "The return type PaymentView is an abstract class or interface. Provide a non abstract / non interface result" +
        " type or a factory method."
    );
    assertThat(telescopeErrors(Map.of("Payment", SideBySideTest::paymentWithCash), cash)).anySatisfy(error ->
      assertThat(error).contains("RECEIPT cannot map Cash: no case of PaymentView takes it")
    );
  }

  @Test
  @DisplayName(
    "the migration guide's receipt mapper, which names no strategy, stops its build at a third kind of payment"
  )
  void theGuidesReceiptMapperStopsAtAThirdPayment() throws IOException {
    final var guide = Files.readString(ROOT.resolve("docs/mapstruct-migration.md")).replaceAll("\\s+", " ");
    assertThat(guide).contains(
      "Because `PaymentView` is an interface, a third case nobody listed stops MapStruct's build, as a case no view" +
        " takes stops telescope's."
    );
    final var receiptMapper = ProcessorHarness.source(
      PACKAGE + ".ReceiptMapper",
      Files.readString(SHOP.resolve("ReceiptMapper.java"))
    );
    assertThat(mapStructErrors(receiptMapper, Map.of(), List.of())).isEmpty();
    assertThat(
      mapStructErrors(
        receiptMapper,
        Map.of("Payment", SideBySideTest::paymentWithCash),
        List.of(ProcessorHarness.source(PACKAGE + ".Cash", CASH))
      )
    ).anySatisfy(error ->
      assertThat(error).startsWith("The return type PaymentView is an abstract class or interface.")
    );
  }

  @Test
  @DisplayName(
    "a rename stops MapStruct's build at its string, and javac checks the telescope mapper: renamed it compiles," +
      " left it does not"
  )
  void aRename() throws IOException {
    assertThat(readme().replaceAll("\\s+", " ")).contains(
      "**A rename** stops both builds. An IDE's plain rename follows telescope's method references, and MapStruct's" +
        " strings only with its plugin."
    );
    final UnaryOperator<String> rename = customer -> replaceOnce(customer, "getName()", "getFullName()");
    assertThat(mapStructErrors(mapStructMapper(), Map.of("Customer", rename), List.of())).anySatisfy(error ->
      assertThat(error).startsWith("No property named \"customer.name\" exists")
    );
    assertThat(
      telescopeErrors(
        Map.of("Customer", rename, "OrderMappers", mappers ->
          replaceOnce(mappers, "Customer::getName", "Customer::getFullName")
        ),
        List.of()
      )
    ).isEmpty();
    assertThat(telescopeErrors(Map.of("Customer", rename), List.of())).anySatisfy(error ->
      assertThat(error).contains("getName")
    );
  }

  @Test
  @DisplayName(
    "MapStruct names a property or a parameter in a string eight times and calls order.total() in a ninth, and one" +
      " line for each kind of payment"
  )
  void namesAndPayments() throws IOException {
    final var block = block();
    final var named = Pattern.compile("(target|source|ignoreUnmappedSourceProperties) = \"").matcher(block);
    var names = 0;
    while (named.find()) names++;
    assertThat(names).isEqualTo(8);
    assertThat(block).contains("expression = \"java(order.total())\"");
    final var cases = Pattern.compile("@SubclassMapping\\(").matcher(block);
    var lines = 0;
    while (cases.find()) lines++;
    assertThat(lines).isEqualTo(
      Files.readString(SHOP.resolve("Payment.java")).replaceAll("(?s).*permits ([^{]*)\\{.*", "$1").split(",").length
    );
    assertThat(readme().replaceAll("\\s+", " ")).contains(
      "MapStruct names a property or a parameter in a string, eight times here, and calls `order.total()` inside a ninth;",
      "**The item list.** MapStruct finds `toItem` on its own. Telescope asks you to name it: `each(Order::getItems, ITEM)`."
    );
  }

  /**
   * The value of {@code owner}'s static field {@code name}, which the test reads from another
   * package at run time, since the loader defines the shop's classes itself.
   */
  private static Object constant(final Class<?> owner, final String name) throws ReflectiveOperationException {
    final var field = owner.getField(name);
    field.setAccessible(true);
    return field.get(null);
  }

  @Test
  @DisplayName(
    "a field nobody reads: MapStruct's toReceipt stops at the order's, RECEIPT only as a mapStrict; ITEM and ORDER stop" +
      " at the cart item's and the checkout's, MapStruct's do not"
  )
  void aFieldNobodyReads() throws IOException {
    assertThat(readme().replaceAll("\\s+", " ")).contains(
      "They differ on a field nobody reads:",
      "**The receipt.** MapStruct's `toReceipt` stops when the order gains one. Telescope's `RECEIPT` stops only as a" +
        " `mapStrict`.",
      "**The item and the order.** Telescope's `ITEM` and `ORDER` stop when the cart item or the checkout gains one." +
        " MapStruct's do not, because a whole parameter used as `source` counts as read; written with an `expression`" +
        " instead, they do.",
      "Telescope checks with `telescope-codegen` on the annotation processor path."
    );
    final UnaryOperator<String> note = order ->
      replaceOnce(
        order,
        "  public BigDecimal getMargin() {",
        "  public String getNote() {\n    return \"gift\";\n  }\n\n  public BigDecimal getMargin() {"
      );
    assertThat(mapStructErrors(mapStructMapper(), Map.of("Order", note), List.of())).containsExactly(
      "Unmapped source property: \"note\"."
    );
    assertThat(telescopeErrors(Map.of("Order", note), List.of())).isEmpty();
    assertThat(
      telescopeErrors(
        Map.of("Order", note, "OrderMappers", mappers ->
          replaceOnce(
            mappers,
            "Mapper<Order, Receipt> RECEIPT = map(Order.class)",
            "Mapper<Order, Receipt> RECEIPT = mapStrict(Order.class)"
          )
        ),
        List.of()
      )
    ).anySatisfy(error -> assertThat(error).contains("RECEIPT").contains("Order.note"));
    final UnaryOperator<String> cartNote = item ->
      replaceOnce(
        item,
        "record CartItem(String sku, int quantity)",
        "record CartItem(String sku, int quantity, String note)"
      );
    assertThat(mapStructErrors(mapStructMapper(), Map.of("CartItem", cartNote), List.of())).isEmpty();
    assertThat(telescopeErrors(Map.of("CartItem", cartNote), List.of())).anySatisfy(error ->
      assertThat(error).contains("CartItem.note")
    );
    final UnaryOperator<String> coupon = checkout ->
      replaceOnce(checkout, "Payment payment)", "Payment payment, String coupon)");
    assertThat(mapStructErrors(mapStructMapper(), Map.of("Checkout", coupon), List.of())).isEmpty();
    assertThat(telescopeErrors(Map.of("Checkout", coupon), List.of())).anySatisfy(error ->
      assertThat(error).contains("Checkout.coupon")
    );
  }

  @Test
  @DisplayName("a call written in an expression gets MapStruct's check of a field nobody reads back")
  void anExpressionGetsTheCheckBack() throws IOException {
    final var expression = ProcessorHarness.source(
      PACKAGE + ".OrderMapper",
      """
      package io.github.eschizoid.telescope.shop;
      import org.mapstruct.*;
      @Mapper(unmappedTargetPolicy = ReportingPolicy.ERROR, unmappedSourcePolicy = ReportingPolicy.ERROR)
      public abstract class OrderMapper {
        Catalog catalog = new Catalog();
        Pricing pricing = new Pricing();
        @Mapping(target = "price", expression = "java(catalog.price(item))")
        abstract Item toItem(CartItem item);
        @Mapping(target = "margin", expression = "java(pricing.margin(checkout))")
        abstract Order toOrder(Checkout checkout);
      }
      """
    );
    assertThat(mapStructErrors(expression, Map.of(), List.of())).isEmpty();
    final UnaryOperator<String> cartNote = item ->
      replaceOnce(
        item,
        "record CartItem(String sku, int quantity)",
        "record CartItem(String sku, int quantity, String note)"
      );
    assertThat(mapStructErrors(expression, Map.of("CartItem", cartNote), List.of())).containsExactly(
      "Unmapped source property: \"note\"."
    );
  }

  @Test
  @DisplayName(
    "the code MapStruct generates for the block imports nothing of MapStruct, which needs no library at run time"
  )
  void mapStructNeedsNoLibraryAtRunTime() throws IOException {
    assertThat(readme().replaceAll("\\s+", " ")).contains(
      "MapStruct still does things telescope does not: it needs no library at run time,"
    );
    final var sources = new ArrayList<JavaFileObject>();
    sources.add(mapStructMapper());
    for (final var name : MODEL) {
      sources.add(ProcessorHarness.source(PACKAGE + "." + name, Files.readString(SHOP.resolve(name + ".java"))));
    }
    final var compiled = ProcessorHarness.compileFully(
      List.<Processor>of(new MappingProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
    assertThat(compiled.success()).as(compiled.errorMessages()).isTrue();
    final var impl = compiled.generated().get(PACKAGE + ".OrderMapperImpl");
    assertThat(impl).isNotNull().doesNotContain("import org.mapstruct");
  }

  @Test
  @DisplayName("what MapStruct does and telescope does not is what the mapping guide says telescope cannot do yet")
  void whatTelescopeCannotDoYet() throws IOException {
    final var guide = Files.readString(ROOT.resolve("docs/mapping.md")).replaceAll("\\s+", " ");
    assertThat(guide).contains("**Match an interface's properties by name.**");
    assertThat(readme().replaceAll("\\s+", " ")).contains("and matches an interface's properties by name.");
  }

  /** An instance of the shop's class {@code name} of {@code loader}, made of {@code args}. */
  private static Object make(final ClassLoader loader, final String name, final Object... args) throws Exception {
    for (final Constructor<?> constructor : loader.loadClass(PACKAGE + "." + name).getDeclaredConstructors()) {
      if (constructor.getParameterCount() != args.length) continue;
      constructor.setAccessible(true);
      return constructor.newInstance(args);
    }
    throw new AssertionError("no constructor of " + name + " takes " + args.length);
  }

  /**
   * A loader that defines the shop's classes itself, so the block's mapper and the classes it reads
   * share one package at run time, and leaves the rest to its parent.
   */
  private static final class ShopFirst extends URLClassLoader {

    ShopFirst(final URL dir) {
      super(new URL[] { dir }, SideBySideTest.class.getClassLoader());
    }

    @Override
    protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
      if (!name.startsWith(PACKAGE + ".") || name.startsWith(PACKAGE + ".SideBySideTest")) {
        return super.loadClass(name, resolve);
      }
      synchronized (getClassLoadingLock(name)) {
        var found = findLoadedClass(name);
        if (found == null) {
          try {
            found = findClass(name);
          } catch (final ClassNotFoundException notHere) {
            return super.loadClass(name, resolve);
          }
        }
        if (resolve) resolveClass(found);
        return found;
      }
    }
  }
}
