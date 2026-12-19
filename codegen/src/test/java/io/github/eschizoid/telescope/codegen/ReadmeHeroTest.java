package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.BootstrapServiceRegistryBuilder;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The README's examples, held to what the code does. The {@code Invoice} record's {@code @Bridge}
 * field compiles every row, and its generated mapper gives what the runtime mapper built from the
 * same rows gives. The hero's order resource is the code both starters' consumer source sets
 * compile, and the same resource written by hand the code the consumer tests compile, line for line
 * in both directions, and the line counts the README gives for the two are the counts of what it
 * shows. On both paths its PATCH keeps what the keep row names, refuses a stale version before
 * writing anything and hands back the order it wrote into, and a line a POST or a PATCH adds is
 * persisted pointing at its order with no adder on the entity.
 */
class ReadmeHeroTest {

  private static final String INVOICE = """
    package rh;

    import static io.github.eschizoid.telescope.Telescope.mapperForward;
    import static io.github.eschizoid.telescope.Telescope.path;
    import static io.github.eschizoid.telescope.mapping.Mapping.compute;
    import static io.github.eschizoid.telescope.mapping.Mapping.drop;
    import static io.github.eschizoid.telescope.mapping.Mapping.to;

    import io.github.eschizoid.telescope.annotations.Bridge;
    import io.github.eschizoid.telescope.conversion.ForwardMapper;

    public record Invoice(String id, Customer customer, long totalCents, String internalNote) {
      @Bridge
      static final ForwardMapper<Invoice, InvoiceDto> DTO = mapperForward(
        Invoice.class,
        InvoiceDto.class,
        // a renamed field
        to(Invoice::id, InvoiceDto::number),
        // a field read through a nested object
        to(path(Invoice::customer, Customer::email), InvoiceDto::billTo),
        // a field built from the whole invoice
        compute(InvoiceDto::total, Money::format),
        // a field left out on purpose
        drop(Invoice::internalNote)
      );

      public static ForwardMapper<Invoice, InvoiceDto> declared() {
        return DTO;
      }
    }
    """;

  private static final List<JavaFileObject> MODEL = List.of(
    ProcessorHarness.source("rh.Invoice", INVOICE),
    ProcessorHarness.source("rh.Customer", "package rh; public record Customer(String name, String email) {}"),
    ProcessorHarness.source(
      "rh.InvoiceDto",
      "package rh; public record InvoiceDto(String number, String billTo, String total) {}"
    ),
    ProcessorHarness.source(
      "rh.Money",
      """
      package rh;
      public final class Money {
        private Money() {}
        public static String format(final Invoice invoice) {
          return String.format("$%d.%02d", invoice.totalCents() / 100, invoice.totalCents() % 100);
        }
      }
      """
    )
  );

  private static final String ORDER = """
    package rh;
    @jakarta.persistence.Entity
    public class Order {
      @jakarta.persistence.Id @jakarta.persistence.GeneratedValue private Long id;
      @jakarta.persistence.Version private Long version;
      private String number;
      private Customer customer;
      private String internalNotes;
      private String delivery;
      public Order() {}
      public Order(final Long id, final Long version) { this.id = id; this.version = version; }
      public Long getId() { return id; }
      public Long getVersion() { return version; }
      public String getNumber() { return number; }
      public void setNumber(final String v) { number = v; }
      public Customer getCustomer() { return customer; }
      public void setCustomer(final Customer v) { customer = v; }
      public String getInternalNotes() { return internalNotes; }
      public void setInternalNotes(final String v) { internalNotes = v; }
      public String getDelivery() { return delivery; }
      public void setDelivery(final String v) { delivery = v; }
    }
    """;

  private static final String ORDER_MAPPERS = """
    package rh;
    import static io.github.eschizoid.telescope.Telescope.edits;
    import static io.github.eschizoid.telescope.Telescope.mapperForward;
    import static io.github.eschizoid.telescope.Telescope.path;
    import static io.github.eschizoid.telescope.mapping.Mapping.keep;
    import static io.github.eschizoid.telescope.mapping.Mapping.to;
    import io.github.eschizoid.telescope.annotations.Bridge;
    import io.github.eschizoid.telescope.conversion.EditMapper;
    import io.github.eschizoid.telescope.conversion.ForwardMapper;
    public final class OrderMappers {
      private OrderMappers() {}
      @Bridge public static final EditMapper<OrderChanges, Order> EDITS = edits(OrderChanges.class, Order.class,
          keep(Order::getNumber, Order::getCustomer, Order::getInternalNotes));
      @Bridge public static final ForwardMapper<Order, OrderDto> DTO = mapperForward(Order.class, OrderDto.class,
          to(path(Order::getCustomer, Customer::name), OrderDto::customerName));
    }
    """;

  private static final List<JavaFileObject> ORDER_MODEL = List.of(
    ProcessorHarness.source("rh.Order", ORDER),
    ProcessorHarness.source("rh.Customer", "package rh; public record Customer(String name, String email) {}"),
    ProcessorHarness.source(
      "rh.OrderChanges",
      "package rh; public record OrderChanges(Long version, String delivery) {}"
    ),
    ProcessorHarness.source(
      "rh.OrderDto",
      "package rh; public record OrderDto(String number, Long version, String customerName, String delivery) {}"
    ),
    ProcessorHarness.source("rh.OrderMappers", ORDER_MAPPERS)
  );

  @Test
  @DisplayName(
    "the hero's order keeps what its keep row names and sends its version, a stale PATCH is refused before" +
      " anything is written, and the handler returns the order patchInto wrote into"
  )
  void heroRefusesAStalePatch() throws Exception {
    final var readme = Files.readString(Path.of(System.getProperty("user.dir")).getParent().resolve("README.md"));
    assertTrue(readme.contains("  @Version private Long version;"), "README no longer shows the order's version");
    // ORDER is an SQL keyword, so a table named after the class is refused by the database.
    assertTrue(
      readme.contains("@Entity @Table(name = \"orders\") @Getter @Setter\npublic class Order {"),
      "README's order has no table name"
    );
    assertTrue(readme.contains("public record OrderChanges(@NotNull Long version,"), "README no longer sends it");
    assertTrue(readme.contains("public record OrderDto(String number, Long version,"), "README no longer returns it");
    // A change to a managed entity reaches the database only when a transaction around it commits:
    // the Spring service's, and on Quarkus the resource's, which spans the mapping of its response.
    assertTrue(
      readme.contains("@Service\n@Transactional\n@RequiredArgsConstructor\npublic class OrderService {"),
      "README's Spring service holds no transaction"
    );
    assertTrue(
      readme.contains("@Path(\"/orders\")\n@Transactional\n@RequiredArgsConstructor\npublic class OrderResource {"),
      "README's Quarkus resource holds no transaction"
    );
    for (final var line : ORDER_MAPPERS.lines()
      .filter(l -> l.contains("EDITS = ") || l.contains("keep("))
      .toList()) {
      assertTrue(readme.contains(line), () -> "README no longer shows: " + line.strip());
    }
    final var sources = ORDER_MODEL.toArray(JavaFileObject[]::new);
    final var generated = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor(), new MapperVerifierProcessor()),
      List.of(),
      sources
    );
    for (final var compilation : List.of(generated, ProcessorHarness.compileFully(List.of(), List.of(), sources))) {
      assertTrue(compilation.success(), () -> compilation.diagnostics().toString());
      try (final var loader = load(compilation)) {
        final var mappers = loader.loadClass("rh.OrderMappers");
        @SuppressWarnings("unchecked")
        final var edits = (EditMapper<Object, Object>) mappers.getField("EDITS").get(null);
        @SuppressWarnings("unchecked")
        final var dto = (ForwardMapper<Object, Object>) mappers.getField("DTO").get(null);
        final var changes = loader.loadClass("rh.OrderChanges").getConstructors()[0];
        // The client reads the order at version 3, and someone else's change takes it to 4.
        final var read = dto.forward(
          loader.loadClass("rh.Order").getConstructor(Long.class, Long.class).newInstance(1L, 3L)
        );
        final var sent = (Long) read.getClass().getMethod("version").invoke(read);
        assertEquals(3L, sent);
        final var order = loader.loadClass("rh.Order").getConstructor(Long.class, Long.class).newInstance(1L, 4L);
        final var stale = changes.newInstance(sent, "EXPRESS");
        final var refused = assertThrows(RuntimeException.class, () -> edits.patchInto(order, stale));
        assertEquals("StaleEditException", refused.getClass().getSimpleName());
        assertEquals(
          "Order 1 has changed since the edit read it: Order.version is 4, and the edit sends 3. Read it again and" +
            " resend the edit.",
          refused.getMessage()
        );
        assertNull(order.getClass().getMethod("getDelivery").invoke(order), "nothing is written");
        order.getClass().getMethod("setNumber", String.class).invoke(order, "SO-1001");
        order.getClass().getMethod("setInternalNotes", String.class).invoke(order, "call first");
        final var reread = dto.forward(order);
        final var fresh = changes.newInstance(reread.getClass().getMethod("version").invoke(reread), "EXPRESS");
        assertSame(order, edits.patchInto(order, fresh), "patchInto returns the order it wrote into");
        assertEquals("EXPRESS", order.getClass().getMethod("getDelivery").invoke(order));
        assertEquals("SO-1001", order.getClass().getMethod("getNumber").invoke(order));
        assertEquals("call first", order.getClass().getMethod("getInternalNotes").invoke(order));
      }
    }
  }

  private static final String SPRING = "spring-boot-starter/src/consumer/java/io/github/eschizoid/telescope/consumer/";
  private static final String QUARKUS = "quarkus/src/consumer/java/io/github/eschizoid/telescope/consumer/";
  private static final String BY_HAND =
    "spring-boot-starter/src/consumerTest/java/io/github/eschizoid/telescope/consumer/byhand/";

  /**
   * Each Java fence of the README's resource, found by the words before it, and the directory the
   * classes it declares compile from: the Spring consumer's for the hero, the Quarkus consumer's
   * for its folded block, and the consumer tests' for the resource written by hand.
   */
  private static final List<List<String>> HERO_FENCES = List.of(
    List.of("Four mapper fields say how", SPRING),
    List.of("The controller hands each request", SPRING),
    List.of("The types it maps between", SPRING),
    List.of("<summary>The same resource on Quarkus</summary>", QUARKUS),
    List.of("<summary>The same resource without a mapping library</summary>", BY_HAND)
  );

  @Test
  @DisplayName(
    "every class the README's resource declares, by hand and on Quarkus too, is the class of its name the consumers" +
      " compile: each README line is in it in order, and each line of it is in the README in order"
  )
  void readmeShowsTheCompiledResource() throws IOException {
    final var root = Path.of(System.getProperty("user.dir")).getParent();
    final var readme = Files.readString(root.resolve("README.md"));
    assertTrue(
      readme.contains("<details>\n<summary>The same resource on Quarkus</summary>\n\n"),
      "README no longer folds the Quarkus resource into a block of its own"
    );
    assertTrue(
      readme.contains("<details>\n<summary>The same resource without a mapping library</summary>\n\n"),
      "README no longer folds the resource written by hand into a block of its own"
    );
    final var shown = new ArrayList<String>();
    for (final var fence : HERO_FENCES) {
      for (final var declaration : declarations(fenceAfter(readme, fence.get(0)))) {
        final var name = nameOf(declaration);
        final var source = fence.get(1) + name + ".java";
        shown.add(source);
        final var compiled = Files.readString(root.resolve(source));
        if (name.equals("Catalog")) {
          // The README's catalog reads a product table the consumer has no need of; the consumer's
          // prices every line alike, behind the same method.
          assertTrue(
            squashed(compiled).contains(squashed("public BigDecimal price(LineDto line)")),
            "README's Catalog#price is not the consumer's"
          );
          continue;
        }
        final var readmeCode = withoutLombok(String.join("\n", declaration));
        assertInOrder(readmeCode.lines().toList(), squashed(compiled), "README shows what " + source + " does not");
        final var lombok = !readmeCode.equals(String.join("\n", declaration));
        assertInOrder(ownLines(compiled, lombok), squashed(readmeCode), "README no longer shows, from " + source + ",");
      }
    }
    for (final var source : List.of(
      SPRING + "OrderMappers.java",
      SPRING + "OrderController.java",
      SPRING + "OrderService.java",
      SPRING + "OrderRepository.java",
      SPRING + "Order.java",
      SPRING + "OrderLine.java",
      SPRING + "Customer.java",
      SPRING + "PlaceOrder.java",
      SPRING + "OrderChanges.java",
      SPRING + "OrderDto.java",
      SPRING + "LineDto.java",
      QUARKUS + "OrderRepository.java",
      QUARKUS + "OrderService.java",
      QUARKUS + "OrderResource.java",
      BY_HAND + "OrderService.java",
      BY_HAND + "OrderController.java"
    )) {
      assertTrue(shown.contains(source), () -> "README no longer shows " + source);
    }
    for (final var verb : List.of(
      "@TelescopeGetMapping(value",
      "@TelescopeGetMapping(to",
      "@TelescopePostMapping(to"
    )) {
      assertTrue(
        fenceAfter(readme, "The controller hands each request").contains(verb),
        () -> "README's controller has no " + verb
      );
    }
  }

  @Test
  @DisplayName(
    "the line counts the README gives, where it opens and above the fold, for its resource and for the same resource" +
      " without a mapping library are the counts of the code it shows"
  )
  void readmeCountsTheCodeItShows() throws IOException {
    final var readme = Files.readString(Path.of(System.getProperty("user.dir")).getParent().resolve("README.md"));
    final var telescope =
      lines(readme, "Four mapper fields say how", "OrderMappers") +
      lines(readme, "The controller hands each request", "OrderController") +
      lines(readme, "The controller hands each request", "OrderService");
    final var byHand =
      lines(readme, "<summary>The same resource without a mapping library</summary>", "OrderService") +
      lines(readme, "<summary>The same resource without a mapping library</summary>", "OrderController");
    final var prose = readme.replaceAll("\\s+", " ");
    for (final var said : List.of(
      "That takes " + telescope + " lines with telescope against " + byHand + " by hand,",
      "the mapper fields, the service and the controller above are " +
        telescope +
        " lines; the hand-written service and controller are " +
        byHand +
        "."
    )) {
      assertTrue(prose.contains(said), () -> "README no longer says: " + said);
    }
  }

  /**
   * The lines of class {@code name} in the fence after {@code marker} that are code: neither blank,
   * nor a comment alone, nor an import.
   */
  private static int lines(final String readme, final String marker, final String name) {
    final var declaration = declarations(fenceAfter(readme, marker))
      .stream()
      .filter(d -> nameOf(d).equals(name))
      .findFirst()
      .orElseThrow(() -> new AssertionError("README's fence after " + marker + " declares no " + name));
    return (int) declaration
      .stream()
      .map(String::strip)
      .filter(l -> !l.isEmpty() && !l.startsWith("//") && !l.startsWith("import "))
      .count();
  }

  /** Each of {@code lines}, squashed, is in {@code text} after the one before it. */
  private static void assertInOrder(final List<String> lines, final String text, final String message) {
    var at = 0;
    for (final var line : lines) {
      final var code = squashed(line);
      if (code.isEmpty() || code.equals("}")) continue;
      final var found = text.indexOf(code, at);
      assertTrue(found >= 0, () -> message + ": " + line.strip());
      at = found + code.length();
    }
  }

  /**
   * The code lines of a compiled class. For an entity the README writes with Lombok, only its
   * annotations and fields: the accessors that follow are the ones Lombok writes.
   */
  private static List<String> ownLines(final String compiled, final boolean lombok) {
    final var own = new ArrayList<String>();
    for (final var line : compiled.lines().toList()) {
      final var code = line.strip();
      if (lombok && ACCESSOR.matcher(code).matches()) break;
      if (isCode(code)) own.add(code);
    }
    return own;
  }

  private static final Pattern ACCESSOR = Pattern.compile("public \\S+ (get|set)\\w*\\(.*\\) \\{");

  private static final Pattern DECLARED = Pattern.compile("\\b(class|interface|record|enum) (\\w+)");

  private static String nameOf(final List<String> declaration) {
    final var name = DECLARED.matcher(String.join("\n", declaration));
    assertTrue(name.find(), () -> "README declares no type in: " + declaration);
    return name.group(2);
  }

  /**
   * {@code code} without the Lombok annotations that stand for accessors the consumer writes out.
   */
  private static String withoutLombok(final String code) {
    return code.replaceAll(" ?@(Getter|Setter)\\b", "");
  }

  /** The body of the first Java fence after {@code marker}, wherever the prose wraps it. */
  private static String fenceAfter(final String readme, final String marker) {
    final var said = Pattern.compile(Pattern.quote(marker).replace(" ", "\\E\\s+\\Q")).matcher(readme);
    assertTrue(said.find(), () -> "README no longer says: " + marker);
    final var start = readme.indexOf("```java\n", said.end()) + "```java\n".length();
    return readme.substring(start, readme.indexOf("\n```", start));
  }

  /**
   * A fence's top-level declarations, each with the annotations, and for the first the imports,
   * above it, line by line. A declaration ends on the line its braces close on.
   */
  private static List<List<String>> declarations(final String fence) {
    final var all = new ArrayList<List<String>>();
    var current = new ArrayList<String>();
    var depth = 0L;
    for (final var line : fence.lines().toList()) {
      if (current.isEmpty() && line.isBlank()) continue;
      current.add(line);
      final var code = line.replaceAll("\"(?:[^\"\\\\]|\\\\.)*\"", "").replaceAll("//.*", "");
      depth +=
        code
          .chars()
          .filter(c -> c == '{')
          .count() -
        code
          .chars()
          .filter(c -> c == '}')
          .count();
      if (code.contains("}") && depth == 0) {
        all.add(current);
        current = new ArrayList<>();
      }
    }
    assertTrue(current.stream().allMatch(String::isBlank), () -> "README's fence ends inside: " + fence);
    return all;
  }

  /**
   * {@code code} with its comments, imports, package and {@code final} modifiers taken out, and
   * then every space, a trailing comma before a closing bracket and a comma that ends it, so a line
   * the README writes as one reads as the source's over several, however the formatter broke it.
   */
  private static String squashed(final String code) {
    return code
      .replaceAll("(?s)/\\*.*?\\*/", "")
      .replaceAll("//[^\\n]*", "")
      .replaceAll("(?m)^\\s*(import|package) [^\\n]*$", "")
      .replace("final ", "")
      .replaceAll("\\s+", "")
      .replaceAll(",([})])", "$1")
      .replaceAll(",$", "");
  }

  /** A line of a class body: not blank, a comment, an import, the package or a closing brace. */
  private static boolean isCode(final String line) {
    return !(
      line.isEmpty() ||
      line.startsWith("/*") ||
      line.startsWith("*") ||
      line.startsWith("//") ||
      line.startsWith("import ") ||
      line.startsWith("package ") ||
      line.equals("}") ||
      line.equals(");")
    );
  }

  @Test
  @DisplayName("the README shows the same mapper rows this test compiles")
  void readmeShowsTheseRows() throws IOException {
    final var readme = Files.readString(Path.of(System.getProperty("user.dir")).getParent().resolve("README.md"));
    for (final var line : INVOICE.lines()
      .filter(l -> l.startsWith("    ") && !l.isBlank())
      .toList()) {
      if (line.contains("declared") || line.contains("return DTO;")) continue;
      assertTrue(readme.contains(line.substring(2)), () -> "README no longer shows: " + line.strip());
    }
  }

  @Test
  @DisplayName("the README's @Bridge field compiles every row, and its generated mapper gives what the runtime gives")
  void heroCompilesAndAgrees() throws Exception {
    final var generated = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor(), new MapperVerifierProcessor()),
      List.of(),
      MODEL.toArray(JavaFileObject[]::new)
    );
    assertTrue(generated.success(), () -> generated.diagnostics().toString());
    assertTrue(generated
      .diagnostics()
      .stream()
      .noneMatch(d -> d.getKind() == Diagnostic.Kind.WARNING), () -> generated.diagnostics().toString());
    final var bridge = generated.generated().get("rh.InvoiceToInvoiceDtoBridge");
    assertTrue(bridge != null && bridge.contains("Money.format("), () ->
      String.valueOf(generated.generated().keySet())
    );

    final var runtime = ProcessorHarness.compileFully(List.of(), List.of(), MODEL.toArray(JavaFileObject[]::new));
    assertTrue(runtime.success(), () -> runtime.diagnostics().toString());

    try (final var onGenerated = load(generated); final var onRuntime = load(runtime)) {
      for (final var customer : new Object[][] { { "Ada", "ada@example.com" }, null }) {
        final Object viaBridge = forward(onGenerated, customer);
        final Object viaRuntime = forward(onRuntime, customer);
        assertEquals(viaRuntime.toString(), viaBridge.toString());
        final var dto = (Record) viaBridge;
        assertEquals("$12.34", dto.getClass().getMethod("total").invoke(dto));
        if (customer == null) assertNull(dto.getClass().getMethod("billTo").invoke(dto));
      }
      assertTrue(declared(onGenerated).explain().toString().contains("InvoiceToInvoiceDtoBridge"));
    }
  }

  private static final String HERO_ORDER = """
    package hero;
    import jakarta.persistence.CascadeType;
    import jakarta.persistence.Entity;
    import jakarta.persistence.FetchType;
    import jakarta.persistence.GeneratedValue;
    import jakarta.persistence.Id;
    import jakarta.persistence.ManyToOne;
    import jakarta.persistence.OneToMany;
    import jakarta.persistence.Table;
    import jakarta.persistence.Version;
    import java.math.BigDecimal;
    import java.util.ArrayList;
    import java.util.List;
    @Entity
    @Table(name = "orders")
    public class Order {
      @Id @GeneratedValue private Long id;
      @Version private Long version;
      private String number;
      @ManyToOne(fetch = FetchType.LAZY) private Customer customer;
      private String internalNotes;
      @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
      private List<OrderLine> lines = new ArrayList<>();
      public Long getId() { return id; }
      public Long getVersion() { return version; }
      public String getNumber() { return number; }
      public void setNumber(final String v) { number = v; }
      public Customer getCustomer() { return customer; }
      public void setCustomer(final Customer v) { customer = v; }
      public String getInternalNotes() { return internalNotes; }
      public void setInternalNotes(final String v) { internalNotes = v; }
      public List<OrderLine> getLines() { return lines; }
      public void setLines(final List<OrderLine> v) { lines = v; }
      public BigDecimal getTotal() {
        return lines.stream().map(l -> l.getUnitPrice().multiply(BigDecimal.valueOf(l.getQuantity())))
          .reduce(BigDecimal.ZERO, BigDecimal::add);
      }
    }
    """;

  private static final String HERO_LINE = """
    package hero;
    import jakarta.persistence.Entity;
    import jakarta.persistence.GeneratedValue;
    import jakarta.persistence.Id;
    import jakarta.persistence.ManyToOne;
    import java.math.BigDecimal;
    @Entity
    public class OrderLine {
      @Id @GeneratedValue private Long id;
      private String sku;
      private int quantity;
      private BigDecimal unitPrice;
      @ManyToOne private Order order;
      public Long getId() { return id; }
      public String getSku() { return sku; }
      public void setSku(final String v) { sku = v; }
      public int getQuantity() { return quantity; }
      public void setQuantity(final int v) { quantity = v; }
      public BigDecimal getUnitPrice() { return unitPrice; }
      public void setUnitPrice(final BigDecimal v) { unitPrice = v; }
      public Order getOrder() { return order; }
      public void setOrder(final Order v) { order = v; }
    }
    """;

  private static final String HERO_CUSTOMER = """
    package hero;
    import jakarta.persistence.Entity;
    import jakarta.persistence.GeneratedValue;
    import jakarta.persistence.Id;
    @Entity
    public class Customer {
      @Id @GeneratedValue private Long id;
      private String name;
      public Long getId() { return id; }
      public String getName() { return name; }
      public void setName(final String v) { name = v; }
    }
    """;

  /**
   * The README's mapper fields, row for row. Its response mapper names no row for the total, which
   * pairs by name with the order's derived {@code getTotal()}.
   */
  private static final String HERO_MAPPERS = """
    package hero;
    import static io.github.eschizoid.telescope.Telescope.edits;
    import static io.github.eschizoid.telescope.Telescope.mapperForward;
    import static io.github.eschizoid.telescope.Telescope.path;
    import static io.github.eschizoid.telescope.mapping.Mapping.compute;
    import static io.github.eschizoid.telescope.mapping.Mapping.drop;
    import static io.github.eschizoid.telescope.mapping.Mapping.keep;
    import static io.github.eschizoid.telescope.mapping.Mapping.service;
    import static io.github.eschizoid.telescope.mapping.Mapping.to;
    import io.github.eschizoid.telescope.annotations.Bridge;
    import io.github.eschizoid.telescope.conversion.EditMapper;
    import io.github.eschizoid.telescope.conversion.ForwardMapper;
    public final class OrderMappers {
      private OrderMappers() {}
      @Bridge public static final EditMapper<PlaceOrder, Order> PLACE = edits(PlaceOrder.class, Order.class,
          keep(Order::getInternalNotes));
      @Bridge public static final EditMapper<OrderChanges, Order> EDITS = edits(OrderChanges.class, Order.class,
          keep(Order::getNumber, Order::getCustomer, Order::getInternalNotes));
      @Bridge public static final EditMapper<LineDto, OrderLine> LINE = edits(LineDto.class, OrderLine.class,
          compute(OrderLine::getUnitPrice, service(Catalog::price)),
          drop(LineDto::unitPrice));
      @Bridge public static final ForwardMapper<Order, OrderDto> DTO = mapperForward(Order.class, OrderDto.class,
          to(path(Order::getCustomer, Customer::getName), OrderDto::customerName));
    }
    """;

  private static final List<JavaFileObject> HERO_MODEL = List.of(
    ProcessorHarness.source("hero.Order", HERO_ORDER),
    ProcessorHarness.source("hero.OrderLine", HERO_LINE),
    ProcessorHarness.source("hero.Customer", HERO_CUSTOMER),
    ProcessorHarness.source(
      "hero.LineDto",
      "package hero; public record LineDto(String sku, int quantity, java.math.BigDecimal unitPrice) {}"
    ),
    ProcessorHarness.source(
      "hero.PlaceOrder",
      "package hero; public record PlaceOrder(String number, Long customer, java.util.List<LineDto> lines) {}"
    ),
    ProcessorHarness.source(
      "hero.OrderChanges",
      "package hero; public record OrderChanges(Long version, java.util.List<LineDto> lines) {}"
    ),
    ProcessorHarness.source(
      "hero.OrderDto",
      "package hero; public record OrderDto(String number, String customerName, java.math.BigDecimal total) {}"
    ),
    ProcessorHarness.source(
      "hero.Catalog",
      """
      package hero;
      public class Catalog {
        public java.math.BigDecimal price(final LineDto line) { return java.math.BigDecimal.TEN; }
      }
      """
    ),
    ProcessorHarness.source("hero.OrderMappers", HERO_MAPPERS)
  );

  @Test
  @DisplayName(
    "a line a POST's forward or a PATCH's patchInto adds is inserted pointing at its order, on both paths, with no" +
      " addLine on the order, and the response carries the total the order derives from its lines, which Hibernate" +
      " does not store"
  )
  void heroLinesPointAtTheirOrder() throws Exception {
    final var readme = Files.readString(Path.of(System.getProperty("user.dir")).getParent().resolve("README.md"));
    for (final var line : HERO_MAPPERS.lines()
      .filter(
        l ->
          l.contains(" = edits(") ||
          l.contains(" = mapperForward(") ||
          l.contains("keep(") ||
          l.contains("compute(") ||
          l.contains("drop(") ||
          l.contains("to(path(")
      )
      .toList()) {
      assertTrue(readme.contains(line.strip()), () -> "README no longer shows: " + line.strip());
    }
    assertFalse(readme.contains("void addLine("), "README's order adds its lines itself");
    final var sources = HERO_MODEL.toArray(JavaFileObject[]::new);
    final var generated = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor(), new MapperVerifierProcessor()),
      List.of(),
      sources
    );
    final var runtime = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    final var outcomes = new ArrayList<String>();
    for (final var compilation : List.of(generated, runtime)) {
      assertTrue(compilation.success(), () -> compilation.diagnostics().toString());
      try (final var loader = load(compilation); final var sessions = sessions(loader, "hero-" + outcomes.size())) {
        assertEquals(
          List.of("customer", "id", "internalNotes", "lines", "number", "version"),
          persisted(loader, sessions),
          "the identifier on its field gives the order field access, so its derived total is not a column"
        );
        outcomes.add(heroOutcome(loader, sessions));
      }
    }
    final var owed =
      "POST: 2 INSERT, 0 entities loaded, customer ok, A of the order; " +
      "PATCH: 1 INSERT, 1 DELETE, version 1, B of the order, answers OrderDto[number=SO-1, customerName=Ada" +
      " Lovelace, total=10]";
    assertEquals(List.of(owed, owed), outcomes);
  }

  /** A session factory over an in-memory database of the hero's entities, with statistics on. */
  private static SessionFactory sessions(final ClassLoader loader, final String name) throws ClassNotFoundException {
    final var bootstrap = new BootstrapServiceRegistryBuilder().applyClassLoader(loader).build();
    final var registry = new StandardServiceRegistryBuilder(bootstrap)
      .applySetting("hibernate.connection.url", "jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1")
      .applySetting("hibernate.hbm2ddl.auto", "create-drop")
      .applySetting("hibernate.generate_statistics", "true")
      .build();
    return new MetadataSources(registry)
      .addAnnotatedClass(loader.loadClass("hero.Order"))
      .addAnnotatedClass(loader.loadClass("hero.OrderLine"))
      .addAnnotatedClass(loader.loadClass("hero.Customer"))
      .buildMetadata()
      .buildSessionFactory();
  }

  /** The persistent attributes Hibernate maps for the hero's order. */
  private static List<String> persisted(final ClassLoader loader, final SessionFactory sessions)
    throws ClassNotFoundException {
    return sessions
      .getMetamodel()
      .entity(loader.loadClass("hero.Order"))
      .getAttributes()
      .stream()
      .map(a -> a.getName())
      .sorted()
      .toList();
  }

  /**
   * What the hero's POST and PATCH write, run as its service runs them, each in a transaction of
   * its own: the entities each flush inserts and deletes, the entities the POST loads, the
   * customer's foreign key, the order's version after the PATCH, the order each new line's foreign
   * key names, and the response the PATCH answers with.
   */
  @SuppressWarnings("unchecked")
  private static String heroOutcome(final ClassLoader loader, final SessionFactory sessions) throws Exception {
    final var mappers = loader.loadClass("hero.OrderMappers");
    final var place = (EditMapper<Object, Object>) mappers.getField("PLACE").get(null);
    final var edits = (EditMapper<Object, Object>) mappers.getField("EDITS").get(null);
    final var dto = (ForwardMapper<Object, Object>) mappers.getField("DTO").get(null);
    final var catalog = loader.loadClass("hero.Catalog").getConstructor().newInstance();
    final var lineDto = loader.loadClass("hero.LineDto").getConstructors()[0];
    final var customerClass = loader.loadClass("hero.Customer");
    final var orderClass = loader.loadClass("hero.Order");
    final var statistics = sessions.getStatistics();
    final Object customer = sessions.fromTransaction(session -> {
      try {
        final var made = customerClass.getConstructor().newInstance();
        customerClass.getMethod("setName", String.class).invoke(made, "Ada Lovelace");
        session.persist(made);
        return customerClass.getMethod("getId").invoke(made);
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    });
    statistics.clear();
    final Object order = sessions.fromTransaction(session -> {
      try {
        final var request = loader
          .loadClass("hero.PlaceOrder")
          .getConstructors()[0].newInstance("SO-1", customer, List.of(lineDto.newInstance("A", 2, null)));
        final var placed = place.with(catalog, session).forward(request);
        session.persist(placed);
        return orderClass.getMethod("getId").invoke(placed);
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    });
    final var posted =
      "POST: " +
      statistics.getEntityInsertCount() +
      " INSERT, " +
      statistics.getEntityLoadCount() +
      " entities loaded, customer " +
      (customer.equals(foreignKey(sessions, "select o.customer.id from Order o where o.id = " + order)) ? "ok" : "?") +
      ", A of " +
      ownerOf(sessions, "A", order);
    statistics.clear();
    final Object answered = sessions.fromTransaction(session -> {
      try {
        final var held = session.find(orderClass, order);
        final var changes = loader
          .loadClass("hero.OrderChanges")
          .getConstructors()[0].newInstance(
            orderClass.getMethod("getVersion").invoke(held),
            List.of(lineDto.newInstance("B", 1, null))
          );
        return dto.forward(edits.with(catalog).patchInto(held, changes));
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    });
    final var patched =
      "PATCH: " +
      statistics.getEntityInsertCount() +
      " INSERT, " +
      statistics.getEntityDeleteCount() +
      " DELETE, version " +
      foreignKey(sessions, "select o.version from Order o where o.id = " + order) +
      ", B of " +
      ownerOf(sessions, "B", order) +
      ", answers " +
      answered;
    return posted + "; " + patched;
  }

  private static Object foreignKey(final SessionFactory sessions, final String query) {
    return sessions.fromSession(session -> session.createQuery(query, Object.class).getSingleResult());
  }

  /** "the order" when line {@code sku}'s foreign key names {@code order}, else what it names. */
  private static String ownerOf(final SessionFactory sessions, final String sku, final Object order) {
    final var key = foreignKey(sessions, "select l.order.id from OrderLine l where l.sku = '" + sku + "'");
    return order.equals(key) ? "the order" : String.valueOf(key);
  }

  private static Object forward(final ClassLoader loader, final Object[] customer) throws Exception {
    return declared(loader).forward(invoice(loader, customer));
  }

  @SuppressWarnings("unchecked")
  private static ForwardMapper<Object, Object> declared(final ClassLoader loader) throws Exception {
    return (ForwardMapper<Object, Object>) loader.loadClass("rh.Invoice").getMethod("declared").invoke(null);
  }

  private static Object invoice(final ClassLoader loader, final Object[] customer) throws Exception {
    final Object owner =
      customer == null
        ? null
        : loader.loadClass("rh.Customer").getConstructors()[0].newInstance(customer[0], customer[1]);
    return loader.loadClass("rh.Invoice").getConstructors()[0].newInstance("INV-1", owner, 1234L, "internal");
  }

  /** A loader over the compiled classes and generated resources, as a class path holds them. */
  private static URLClassLoader load(final ProcessorHarness.Compilation compilation) throws IOException {
    final var dir = Files.createTempDirectory("readme-hero");
    for (final var e : compilation.classes().entrySet()) {
      write(dir.resolve(e.getKey().replace('.', '/') + ".class"), e.getValue());
    }
    for (final var e : compilation.resources().entrySet()) write(dir.resolve(e.getKey()), e.getValue().getBytes());
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, ReadmeHeroTest.class.getClassLoader());
  }

  private static void write(final Path file, final byte[] bytes) throws IOException {
    Files.createDirectories(file.getParent());
    Files.write(file, bytes);
  }
}
