package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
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
 * The examples of the entity guide, {@code docs/changing-an-entity.md}, and the {@code @Bridge}
 * field of the type conversion guide, held to what the code does. The {@code Invoice} record's
 * {@code @Bridge} field compiles every row, and its generated mapper gives what the runtime mapper
 * built from the same rows gives. The guide's order resource is the code both starters' consumer
 * source sets compile, and the same resource written by hand the code the consumer tests compile: a
 * block that shows whole classes line for line in both directions, and a block that shows part of a
 * class line for line in order. On both paths its PATCH keeps what the keep row names, refuses a
 * stale version before writing anything and hands back the order it wrote into, and a line a POST
 * or a PATCH adds is persisted pointing at its order with no adder on the entity. A column added to
 * the order fails the build with the errors the guide shows, until the keep row it shows names it.
 */
class EntityGuideTest {

  private static final String INVOICE = """
    package rh;

    import static io.github.eschizoid.telescope.Telescope.mapperForward;
    import static io.github.eschizoid.telescope.Telescope.path;
    import static io.github.eschizoid.telescope.mapping.Mapping.compute;
    import static io.github.eschizoid.telescope.mapping.Mapping.drop;
    import static io.github.eschizoid.telescope.mapping.Mapping.to;

    import io.github.eschizoid.telescope.annotations.Bridge;
    import io.github.eschizoid.telescope.conversion.Mapper;

    public record Invoice(String id, Customer customer, long totalCents, String internalNote) {
      @Bridge
      static final Mapper<Invoice, InvoiceDto> DTO = mapperForward(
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

      public static Mapper<Invoice, InvoiceDto> declared() {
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
    import static io.github.eschizoid.telescope.Telescope.apply;
    import static io.github.eschizoid.telescope.Telescope.map;
    import io.github.eschizoid.telescope.conversion.Mapper;
    import io.github.eschizoid.telescope.conversion.Updater;
    public interface OrderMappers {
      Updater<OrderChanges, Order> CHANGES = apply(OrderChanges.class).to(Order.class)
          .except(OrderChanges::version)
          .protect(Order::getInternalNotes);
      Mapper<Order, OrderDto> DTO = map(Order.class).to(OrderDto.class)
          .set(OrderDto::customerName).from(Order::getCustomer, Customer::name);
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
    "the hero's updater writes what a PATCH sends, keeps what it does not name, and leaves the version it carries to" +
      " the service, which the guide shows comparing it in one line"
  )
  void heroLeavesTheVersionToTheService() throws Exception {
    final var guide = Files.readString(Path.of(System.getProperty("user.dir")).getParent().resolve(GUIDE));
    assertTrue(guide.contains("  @Version private Long version;"), "guide no longer shows the order's version");
    // ORDER is an SQL keyword, so a table named after the class is refused by the database.
    assertTrue(
      guide.contains("@Entity @Table(name = \"orders\") @Getter @Setter\npublic class Order {"),
      "guide's order has no table name"
    );
    assertTrue(guide.contains("public record OrderChanges(@NotNull Long version,"), "guide no longer sends it");
    assertTrue(guide.contains("public record OrderDto(String number, Long version,"), "guide no longer returns it");
    assertTrue(
      guide.contains(
        "if (!order.getVersion().equals(sent.version())) throw new StaleEditException(order, order.getVersion()," +
          " sent.version());"
      ),
      "guide's service no longer compares the version in one line"
    );
    // A change to a managed entity reaches the database only when a transaction around it commits:
    // the Spring service's, and on Quarkus the resource's, which spans the mapping of its response.
    assertTrue(
      guide.contains("@Service\n@Transactional\n@RequiredArgsConstructor\npublic class OrderService {"),
      "guide's Spring service holds no transaction"
    );
    final var quarkus = Files.readString(Path.of(System.getProperty("user.dir")).getParent().resolve(QUARKUS_README));
    assertTrue(
      quarkus.contains("@Path(\"/orders\")\n@Transactional\n@RequiredArgsConstructor\npublic class OrderResource {"),
      "the Quarkus guide's resource holds no transaction"
    );
    // The Spring controller holds the transaction too, so each response is mapped inside it and
    // reads the lazy customer and lines whether Open Session In View is on or off.
    assertTrue(
      guide.contains("@RestController\n@RequestMapping(\"/orders\")\n@Transactional\n@RequiredArgsConstructor\nclass"),
      "guide's Spring controller holds no transaction"
    );
    for (final var line : List.of(".except(OrderChanges::version)", ".protect(Order::getInternalNotes);")) {
      assertTrue(guide.contains(line), () -> "guide no longer shows: " + line);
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
        final var changes = (Updater<Object, Object>) mappers.getField("CHANGES").get(null);
        @SuppressWarnings("unchecked")
        final var dto = (Mapper<Object, Object>) mappers.getField("DTO").get(null);
        final var sent = loader.loadClass("rh.OrderChanges").getConstructors()[0];
        final var order = loader.loadClass("rh.Order").getConstructor(Long.class, Long.class).newInstance(1L, 4L);
        order.getClass().getMethod("setNumber", String.class).invoke(order, "SO-1001");
        order.getClass().getMethod("setInternalNotes", String.class).invoke(order, "call first");
        // The client read version 3: the updater writes the change and leaves the version alone,
        // since comparing it is the service's.
        assertSame(order, changes.update(order, sent.newInstance(3L, "EXPRESS")), "update returns the order");
        assertEquals("EXPRESS", order.getClass().getMethod("getDelivery").invoke(order));
        assertEquals(4L, order.getClass().getMethod("getVersion").invoke(order));
        assertEquals("SO-1001", order.getClass().getMethod("getNumber").invoke(order));
        assertEquals("call first", order.getClass().getMethod("getInternalNotes").invoke(order));
        final var read = dto.map(order);
        assertEquals(4L, read.getClass().getMethod("version").invoke(read));
      }
    }
  }

  private static final String SPRING = "spring-boot-starter/src/consumer/java/io/github/eschizoid/telescope/consumer/";
  private static final String QUARKUS = "quarkus/src/consumer/java/io/github/eschizoid/telescope/consumer/";
  private static final String BY_HAND =
    "spring-boot-starter/src/consumerTest/java/io/github/eschizoid/telescope/consumer/byhand/";

  /** The page the hero is on, and the guide that shows its resource on Quarkus. */
  private static final String GUIDE = "docs/changing-an-entity.md";

  private static final String QUARKUS_README = "quarkus/README.md";

  /**
   * Each Java fence of the hero's resource that shows whole classes: the page it is on, the words
   * before it, and the directory the classes it declares compile from: the Spring consumer's for
   * the hero, the Quarkus consumer's for the Quarkus guide's block, and the consumer tests' for the
   * resource written by hand.
   */
  private static final List<List<String>> HERO_FENCES = List.of(
    List.of(GUIDE, "The request is two records", SPRING),
    List.of(GUIDE, "This catalog holds two products", SPRING),
    List.of(GUIDE, "The response is two records", SPRING),
    List.of(GUIDE, "The controller hands each request", SPRING),
    List.of(GUIDE, "<summary>The entities and the PATCH body</summary>", SPRING),
    List.of(QUARKUS_README, "on Quarkus. Its entities, records and mapper fields", QUARKUS),
    List.of(GUIDE, "<summary>The same resource without a mapping library</summary>", BY_HAND)
  );

  /**
   * The words before the guide's fence of the hand-written change method, which the fold of the
   * resource written by hand leaves to the opening.
   */
  private static final String HAND_WRITTEN_CHANGE = "You have written this method before";

  /**
   * Each Java fence of the guide's resource that shows part of one class, found by the words before
   * it, and the source of that class.
   */
  private static final List<List<String>> PART_FENCES = List.of(
    List.of(HAND_WRITTEN_CHANGE, BY_HAND + "OrderService.java"),
    List.of("Telescope needs neither", SPRING + "OrderMappers.java"),
    List.of("compares the version in one line", SPRING + "OrderService.java"),
    List.of("is built from the request", SPRING + "OrderMappers.java"),
    List.of("The handler maps the entity the service answers", SPRING + "OrderController.java"),
    List.of("Its one row reads", SPRING + "OrderMappers.java")
  );

  @Test
  @DisplayName(
    "every class the guide's resource declares, by hand and on Quarkus too, is the class of its name the consumers" +
      " compile: each guide line is in it in order, and each line of it is in the guide in order"
  )
  void guideShowsTheCompiledResource() throws IOException {
    final var root = Path.of(System.getProperty("user.dir")).getParent();
    final var guide = Files.readString(root.resolve(GUIDE));
    assertTrue(
      guide.contains("<details>\n<summary>The same resource without a mapping library</summary>\n\n"),
      "guide no longer folds the resource written by hand into a block of its own"
    );
    final var handWrittenChange = fenceAfter(guide, HAND_WRITTEN_CHANGE);
    final var shown = new ArrayList<String>();
    for (final var fence : HERO_FENCES) {
      final var page = Files.readString(root.resolve(fence.get(0)));
      for (final var declaration : declarations(fenceAfter(page, fence.get(1)))) {
        final var name = nameOf(declaration);
        final var source = fence.get(2) + name + ".java";
        shown.add(source);
        final var compiled = Files.readString(root.resolve(source));
        final var guideCode = withoutLombok(String.join("\n", declaration));
        assertInOrder(guideCode.lines().toList(), squashed(compiled), "guide shows what " + source + " does not");
        final var lombok = !guideCode.equals(String.join("\n", declaration));
        // The hand-written service's change method is the opening's, after the rest of the class.
        final var whole = source.equals(BY_HAND + "OrderService.java")
          ? guideCode + "\n" + handWrittenChange
          : guideCode;
        assertInOrder(ownLines(compiled, lombok), squashed(whole), "guide no longer shows, from " + source + ",");
      }
    }
    for (final var source : List.of(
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
      SPRING + "LineRequest.java",
      SPRING + "LineChanges.java",
      SPRING + "Priced.java",
      SPRING + "Delivery.java",
      SPRING + "Catalog.java",
      QUARKUS + "OrderRepository.java",
      QUARKUS + "OrderService.java",
      QUARKUS + "OrderResource.java",
      BY_HAND + "OrderService.java",
      BY_HAND + "OrderController.java"
    )) {
      assertTrue(shown.contains(source), () -> "guide no longer shows " + source);
    }
    for (final var fence : PART_FENCES) {
      final var part = fenceAfter(guide, fence.get(0));
      final var compiled = squashed(Files.readString(root.resolve(fence.get(1))));
      assertInOrder(
        part.lines().toList(),
        compiled,
        "guide shows, after " + fence.get(0) + ", what " + fence.get(1) + " does not"
      );
    }
    // The mapper class is shown one field at a time, in the section each field belongs to: every
    // line
    // of it but its declaration is in one of those fences.
    final var mapperFences = new StringBuilder();
    for (final var fence : PART_FENCES) {
      if (fence.get(1).endsWith("OrderMappers.java")) mapperFences.append(squashed(fenceAfter(guide, fence.get(0))));
    }
    for (final var line : ownLines(Files.readString(root.resolve(SPRING + "OrderMappers.java")), false)) {
      if (line.startsWith("public interface OrderMappers")) continue;
      assertTrue(
        mapperFences.toString().contains(squashed(line)),
        () -> "guide shows no line of OrderMappers: " + line
      );
    }
    for (final var verb : List.of("@GetMapping(\"/{number}\")", "@GetMapping\n", "@PostMapping\n")) {
      assertTrue(
        fenceAfter(guide, "The controller hands each request").contains(verb),
        () -> "guide's controller has no " + verb
      );
    }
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
   * The code lines of a compiled class. For an entity the guide writes with Lombok, only its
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
    assertTrue(name.find(), () -> "guide declares no type in: " + declaration);
    return name.group(2);
  }

  /**
   * {@code code} without the Lombok annotations that stand for accessors the consumer writes out.
   */
  private static String withoutLombok(final String code) {
    return code.replaceAll(" ?@(Getter|Setter)\\b", "");
  }

  /** The body of the first Java fence after {@code marker}, wherever the prose wraps it. */
  private static String fenceAfter(final String guide, final String marker) {
    final var said = Pattern.compile(Pattern.quote(marker).replace(" ", "\\E\\s+\\Q")).matcher(guide);
    assertTrue(said.find(), () -> "guide no longer says: " + marker);
    final var start = guide.indexOf("```java\n", said.end()) + "```java\n".length();
    return guide.substring(start, guide.indexOf("\n```", start));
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
    assertTrue(current.stream().allMatch(String::isBlank), () -> "guide's fence ends inside: " + fence);
    return all;
  }

  /**
   * {@code code} with its comments, imports, package and {@code final} modifiers taken out, and
   * then every space, a trailing comma before a closing bracket and a comma that ends it, so a line
   * the guide writes as one reads as the source's over several, however the formatter broke it.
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

  /** The guide's model as the Spring consumer compiles it, each class its source on disk. */
  private static final List<String> CONSUMER_MODEL = List.of(
    "Order",
    "OrderLine",
    "Customer",
    "Delivery",
    "LineRequest",
    "LineChanges",
    "Priced",
    "LineDto",
    "PlaceOrder",
    "OrderChanges",
    "OrderDto",
    "Catalog",
    "OrderMappers"
  );

  /** The column the guide adds to the order. */
  private static final String COLUMN = "private String trackingNumber;";

  /**
   * The consumer's model with the guide's column added to its order, and {@code mappers} applied to
   * its mapper fields. The validation annotations, which this class path does not hold and no
   * mapper reads, are left out.
   */
  private static JavaFileObject[] withTheColumn(final UnaryOperator<String> mappers) throws IOException {
    final var root = Path.of(System.getProperty("user.dir")).getParent();
    final var sources = new ArrayList<JavaFileObject>();
    for (final var name : CONSUMER_MODEL) {
      var text = Files.readString(root.resolve(SPRING + name + ".java"))
        .replaceAll("(?m)^import jakarta\\.validation\\.[^\\n]*\\n", "")
        .replaceAll("@Not(Blank|Null|Empty) ", "");
      if (name.equals("Order")) text = text.replace(
        "  public BigDecimal getTotal() {",
        "  " +
          COLUMN +
          "\n  public String getTrackingNumber() { return trackingNumber; }\n" +
          "  public void setTrackingNumber(final String v) { trackingNumber = v; }\n" +
          "  public BigDecimal getTotal() {"
      );
      if (name.equals("OrderMappers")) text = mappers.apply(text);
      sources.add(ProcessorHarness.source("io.github.eschizoid.telescope.consumer." + name, text));
    }
    return sources.toArray(JavaFileObject[]::new);
  }

  @Test
  @DisplayName(
    "the column the guide adds to its order stops the build of the mapper placing an order with the error the guide" +
      " shows, the mapper refuses it when first used without the processor, and the word the guide shows lets it compile"
  )
  void aNewColumnFailsTheBuild() throws Exception {
    final var guide = Files.readString(Path.of(System.getProperty("user.dir")).getParent().resolve(GUIDE));
    assertTrue(
      guide.replaceAll("\\s+", " ").contains("Someone adds `" + COLUMN + "` to `Order`."),
      "guide no longer adds the column"
    );
    final var broken = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor(), new MapperVerifierProcessor()),
      List.of(),
      withTheColumn(UnaryOperator.identity())
    );
    assertFalse(broken.success(), "the column compiles with nothing filling it");
    final var said = textFence(guide, "the annotation processor path, the build stops")
      .lines()
      .map(String::strip)
      .toList();
    assertEquals(
      said,
      broken
        .diagnostics()
        .stream()
        .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
        .flatMap(d -> ("error: " + d.getMessage(Locale.ROOT)).lines())
        .map(String::strip)
        .toList()
    );

    final var unprocessed = ProcessorHarness.compileFully(
      List.of(),
      List.of(),
      withTheColumn(UnaryOperator.identity())
    );
    assertTrue(unprocessed.success(), () -> unprocessed.diagnostics().toString());
    try (final var loader = load(unprocessed)) {
      @SuppressWarnings("unchecked")
      final var place = (Mapper<Object, Object>) loader
        .loadClass("io.github.eschizoid.telescope.consumer.OrderMappers")
        .getField("PLACE")
        .get(null);
      final var request = loader
        .loadClass("io.github.eschizoid.telescope.consumer.PlaceOrder")
        .getConstructors()[0].newInstance("SO-1", null, null, List.of());
      final var refused = assertThrows(RuntimeException.class, () -> place.map(request));
      assertTrue(String.valueOf(refused.getMessage()).contains("Order.trackingNumber"), () -> String.valueOf(refused));
    }

    final var word = fenceAfter(guide, "If they may not, leave it empty on purpose").strip();
    assertEquals(".set(Order::getTrackingNumber).to(null)", word);
    final var fixed = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor(), new MapperVerifierProcessor()),
      List.of(),
      withTheColumn(text -> {
        final var place = "    .to(null)\n    .each(Order::getLines, NEW_LINE);";
        assertTrue(text.contains(place), "the consumer's PLACE moved");
        return text.replace(place, "    .to(null)\n    " + word + "\n    .each(Order::getLines, NEW_LINE);");
      })
    );
    assertTrue(fixed.success(), () -> fixed.diagnostics().toString());
  }

  /**
   * The body of the first fence of any language after {@code marker}, wherever the prose wraps it.
   */
  private static String textFence(final String guide, final String marker) {
    final var said = Pattern.compile(Pattern.quote(marker).replace(" ", "\\E\\s+\\Q")).matcher(guide);
    assertTrue(said.find(), () -> "guide no longer says: " + marker);
    final var start = guide.indexOf('\n', guide.indexOf("```", said.end())) + 1;
    return guide.substring(start, guide.indexOf("\n```", start));
  }

  @Test
  @DisplayName("the type conversion guide shows the same mapper rows this test compiles")
  void typeConversionShowsTheseRows() throws IOException {
    final var guide = Files.readString(
      Path.of(System.getProperty("user.dir")).getParent().resolve("docs/type-conversion.md")
    );
    for (final var line : INVOICE.lines()
      .filter(l -> l.startsWith("    ") && !l.isBlank())
      .toList()) {
      if (line.contains("declared") || line.contains("return DTO;")) continue;
      assertTrue(guide.contains(line.substring(2)), () -> "guide no longer shows: " + line.strip());
    }
  }

  @Test
  @DisplayName(
    "the type conversion guide's @Bridge field compiles every row, and its generated mapper gives what the runtime" +
      " gives"
  )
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
   * The guide's mapper fields, row for row. Its response mapper names no row for the total, which
   * pairs by name with the order's derived {@code getTotal()}.
   */
  private static final String HERO_MAPPERS = """
    package hero;
    import static io.github.eschizoid.telescope.Telescope.apply;
    import static io.github.eschizoid.telescope.Telescope.map;
    import io.github.eschizoid.telescope.conversion.Mapper;
    import io.github.eschizoid.telescope.conversion.Updater;
    public interface OrderMappers {
      Mapper<LineRequest, OrderLine> NEW_LINE = map(LineRequest.class).to(OrderLine.class)
          .set(OrderLine::getUnitPrice).using(Catalog::price);
      Mapper<PlaceOrder, Order> PLACE = map(PlaceOrder.class).to(Order.class)
          .set(Order::getInternalNotes).to(null)
          .each(Order::getLines, NEW_LINE);
      Updater<LineChanges, OrderLine> LINE = apply(LineChanges.class).to(OrderLine.class)
          .matching(OrderLine::getId)
          .setOnce(OrderLine::getSku).from(LineChanges::sku)
          .setOnce(OrderLine::getUnitPrice).using(Catalog::price);
      Updater<OrderChanges, Order> CHANGES = apply(OrderChanges.class).to(Order.class)
          .each(Order::getLines, LINE)
          .except(OrderChanges::version)
          .protect(Order::getInternalNotes);
      Mapper<Order, OrderDto> DTO = map(Order.class).to(OrderDto.class)
          .set(OrderDto::customerName).from(Order::getCustomer, Customer::getName);
    }
    """;

  private static final List<JavaFileObject> HERO_MODEL = List.of(
    ProcessorHarness.source("hero.Order", HERO_ORDER),
    ProcessorHarness.source("hero.OrderLine", HERO_LINE),
    ProcessorHarness.source("hero.Customer", HERO_CUSTOMER),
    ProcessorHarness.source("hero.Priced", "package hero; public interface Priced { String sku(); }"),
    ProcessorHarness.source(
      "hero.LineRequest",
      "package hero; public record LineRequest(String sku, int quantity) implements Priced {}"
    ),
    ProcessorHarness.source(
      "hero.LineChanges",
      "package hero; public record LineChanges(Long id, String sku, Integer quantity) implements Priced {}"
    ),
    ProcessorHarness.source(
      "hero.PlaceOrder",
      "package hero; public record PlaceOrder(String number, Long customer, java.util.List<LineRequest> lines) {}"
    ),
    ProcessorHarness.source(
      "hero.OrderChanges",
      "package hero; public record OrderChanges(Long version, java.util.List<LineChanges> lines) {}"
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
        public java.math.BigDecimal price(final Priced line) { return java.math.BigDecimal.TEN; }
      }
      """
    ),
    ProcessorHarness.source("hero.OrderMappers", HERO_MAPPERS)
  );

  @Test
  @DisplayName(
    "a line a POST's map or a PATCH's update adds is inserted pointing at its order, on both paths, with no addLine" +
      " on the order, a held line not sent stays, and the response carries the total the order derives from its" +
      " lines, which Hibernate does not store"
  )
  void heroLinesPointAtTheirOrder() throws Exception {
    final var guide = Files.readString(Path.of(System.getProperty("user.dir")).getParent().resolve(GUIDE));
    for (final var line : HERO_MAPPERS.lines()
      .filter(l -> l.contains(" = map(") || l.contains(" = apply(") || l.strip().startsWith("."))
      .toList()) {
      assertTrue(guide.contains(line.strip()), () -> "guide no longer shows: " + line.strip());
    }
    assertFalse(guide.contains("void addLine("), "guide's order adds its lines itself");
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
      "PATCH: 1 INSERT, 0 DELETE, version 1, B of the order, answers OrderDto[number=SO-1, customerName=Ada" +
      " Lovelace, total=30.00]";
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
    final var place = (Mapper<Object, Object>) mappers.getField("PLACE").get(null);
    final var edits = (Updater<Object, Object>) mappers.getField("CHANGES").get(null);
    final var dto = (Mapper<Object, Object>) mappers.getField("DTO").get(null);
    final var catalog = loader.loadClass("hero.Catalog").getConstructor().newInstance();
    final var lineRequest = loader.loadClass("hero.LineRequest").getConstructors()[0];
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
          .getConstructors()[0].newInstance("SO-1", customer, List.of(lineRequest.newInstance("A", 2)));
        final var placed = place.with(catalog, session).map(request);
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
            List.of(loader.loadClass("hero.LineChanges").getConstructors()[0].newInstance(null, "B", 1))
          );
        final var changed = edits.with(catalog).update(held, changes);
        session.flush();
        return dto.map(changed);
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
    return declared(loader).map(invoice(loader, customer));
  }

  @SuppressWarnings("unchecked")
  private static Mapper<Object, Object> declared(final ClassLoader loader) throws Exception {
    return (Mapper<Object, Object>) loader.loadClass("rh.Invoice").getMethod("declared").invoke(null);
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
    final var dir = Files.createTempDirectory("entity-guide");
    for (final var e : compilation.classes().entrySet()) {
      write(dir.resolve(e.getKey().replace('.', '/') + ".class"), e.getValue());
    }
    for (final var e : compilation.resources().entrySet()) write(dir.resolve(e.getKey()), e.getValue().getBytes());
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, EntityGuideTest.class.getClassLoader());
  }

  private static void write(final Path file, final byte[] bytes) throws IOException {
    Files.createDirectories(file.getParent());
    Files.write(file, bytes);
  }
}
