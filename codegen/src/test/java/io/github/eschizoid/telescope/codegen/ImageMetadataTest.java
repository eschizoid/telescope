package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The native-image metadata the processor writes for the chains and updaters of a compilation: what
 * their conversions open registered whole, what they hand across unchanged left out, the classes
 * their words name, and the classes declaring them for lambda serialization, in a folder of their
 * own.
 */
class ImageMetadataTest {

  private static final String HOLDER = """
    package im;

    import static io.github.eschizoid.telescope.Telescope.apply;
    import static io.github.eschizoid.telescope.Telescope.map;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import io.github.eschizoid.telescope.conversion.Updater;

    public interface Mappers {
      Mapper<Order, OrderView> VIEW = map(Order.class)
        .to(OrderView.class)
        .set(OrderView::code)
        .from(Order::getNumber, Codes::code);
      Updater<LineChange, Line> LINE = apply(LineChange.class).to(Line.class).matching(Line::getId);
      Updater<OrderChange, Order> CHANGE = apply(OrderChange.class).to(Order.class).each(Order::getLines, LINE);
    }
    """;

  private static final List<String> TYPES = List.of(
    "im.Order",
    """
    package im;
    public class Order {
      private String number;
      private Customer customer;
      private java.util.List<Line> lines = new java.util.ArrayList<>();
      private Status status;
      private Stamp placed;
      public String getNumber() { return number; }
      public void setNumber(final String v) { number = v; }
      public Customer getCustomer() { return customer; }
      public void setCustomer(final Customer v) { customer = v; }
      public java.util.List<Line> getLines() { return lines; }
      public void setLines(final java.util.List<Line> v) { lines = v; }
      public Status getStatus() { return status; }
      public void setStatus(final Status v) { status = v; }
      public Stamp getPlaced() { return placed; }
      public void setPlaced(final Stamp v) { placed = v; }
    }
    """,
    "im.Customer",
    "package im; public record Customer(String name) {}",
    "im.CustomerView",
    "package im; public record CustomerView(String name) {}",
    "im.Line",
    """
    package im;
    public class Line {
      private Long id;
      private int quantity;
      public Long getId() { return id; }
      public void setId(final Long v) { id = v; }
      public int getQuantity() { return quantity; }
      public void setQuantity(final int v) { quantity = v; }
    }
    """,
    "im.LineView",
    "package im; public record LineView(Long id, int quantity) {}",
    "im.LineChange",
    "package im; public record LineChange(Long id, Integer quantity) {}",
    "im.OrderChange",
    "package im; public record OrderChange(java.util.List<LineChange> lines) {}",
    "im.Status",
    "package im; public enum Status { PLACED, PAID }",
    "im.StatusView",
    "package im; public enum StatusView { PLACED, PAID }",
    "im.Stamp",
    """
    package im;
    public final class Stamp {
      private final long millis;
      public Stamp(final long millis) { this.millis = millis; }
      public long getMillis() { return millis; }
      public Zone getZone() { return new Zone(); }
    }
    """,
    "im.Zone",
    "package im; public final class Zone { public String getId() { return \"UTC\"; } }",
    "im.OrderView",
    """
    package im;
    public record OrderView(
      String code,
      CustomerView customer,
      java.util.List<LineView> lines,
      StatusView status,
      Stamp placed
    ) {}
    """,
    "im.BaseCodes",
    "package im; public class BaseCodes { public static String code(final String n) { return n; } }",
    "im.Codes",
    "package im; public final class Codes extends BaseCodes {}"
  );

  private static Map<String, String> metadata(final List<String> options, final String... extra) {
    final var sources = new ArrayList<JavaFileObject>();
    sources.add(ProcessorHarness.source("im.Mappers", HOLDER));
    for (var i = 0; i < TYPES.size(); i += 2) sources.add(ProcessorHarness.source(TYPES.get(i), TYPES.get(i + 1)));
    for (var i = 0; i < extra.length; i += 2) sources.add(ProcessorHarness.source(extra[i], extra[i + 1]));
    final var compilation = ProcessorHarness.compile(
      List.of(new BridgeProcessor()),
      options,
      sources.toArray(JavaFileObject[]::new)
    );
    assertTrue(compilation.success(), compilation.diagnostics().toString());
    return compilation
      .resources()
      .entrySet()
      .stream()
      .filter(entry -> entry.getKey().startsWith(ImageMetadata.FOLDER))
      .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  private static String file(final Map<String, String> metadata, final String name) {
    return metadata
      .entrySet()
      .stream()
      .filter(entry -> entry.getKey().endsWith("/" + name))
      .map(Map.Entry::getValue)
      .findFirst()
      .orElseThrow(() -> new AssertionError("no " + name + " among " + metadata.keySet()));
  }

  private static String whole(final String name) {
    return (
      "{\"name\": \"" +
      name +
      "\", \"allDeclaredConstructors\": true, \"allDeclaredMethods\": true, \"allDeclaredFields\": true}"
    );
  }

  @Test
  @DisplayName(
    "what a conversion opens is registered whole: the pair, and each pair of properties whose classes differ, through" +
      " lists and enums"
  )
  void openedClassesAreRegisteredWhole() {
    final var reflect = file(metadata(List.of()), "reflect-config.json");
    for (final var name : new String[] {
      "im.Order",
      "im.OrderView",
      "im.Customer",
      "im.CustomerView",
      "im.Line",
      "im.LineView",
      "im.Status",
      "im.StatusView",
    })
      assertTrue(reflect.contains(whole(name)), name + " in " + reflect);
  }

  @Test
  @DisplayName("a class handed across unchanged is not registered, nor anything below it")
  void handedAcrossIsLeftOut() {
    final var reflect = file(metadata(List.of()), "reflect-config.json");
    assertFalse(reflect.contains("im.Stamp"), reflect);
    assertFalse(reflect.contains("im.Zone"), reflect);
  }

  @Test
  @DisplayName("an updater's each registers its element pair, and the class an updater sends")
  void eachElementPairsAreRegistered() {
    final var reflect = file(metadata(List.of()), "reflect-config.json");
    assertTrue(reflect.contains(whole("im.OrderChange")), reflect);
    assertTrue(reflect.contains(whole("im.LineChange")), reflect);
  }

  @Test
  @DisplayName(
    "a class a word names is registered whole, with the class declaring the method it inherits, and the JDK is not"
  )
  void namedClassesAreRegistered() {
    final var reflect = file(metadata(List.of()), "reflect-config.json");
    assertTrue(reflect.contains(whole("im.Codes")), reflect);
    assertTrue(reflect.contains(whole("im.BaseCodes")), reflect);
    assertFalse(reflect.contains("\"java."), reflect);
  }

  @Test
  @DisplayName("a renamed property opens the pair from the type its step gives into the property's, through lists")
  void renamedPropertiesAreRegistered() {
    final var reflect = file(
      metadata(
        List.of(),
        "im.Renamed",
        """
        package im;

        import static io.github.eschizoid.telescope.Telescope.map;

        import io.github.eschizoid.telescope.conversion.Mapper;

        public interface Renamed {
          Mapper<Order, Badge> BADGE = map(Order.class)
            .to(Badge.class)
            .set(Badge::state)
            .from(Order::getStatus)
            .set(Badge::entries)
            .from(Order::getLines);
        }
        """,
        "im.Level",
        "package im; public enum Level { PLACED, PAID }",
        "im.Entry",
        "package im; public record Entry(Long id, int quantity) {}",
        "im.Badge",
        "package im; public record Badge(Level state, java.util.List<Entry> entries) {}"
      ),
      "reflect-config.json"
    );
    assertTrue(reflect.contains(whole("im.Level")), reflect);
    assertTrue(reflect.contains(whole("im.Entry")), reflect);
  }

  @Test
  @DisplayName("a class a word names in a file with a module import is registered whole")
  void namedThroughAModuleImport() {
    final var reflect = file(
      metadata(
        List.of(),
        "im.Modular",
        """
        package im;

        import module java.base;

        import static io.github.eschizoid.telescope.Telescope.map;

        import io.github.eschizoid.telescope.conversion.Mapper;

        public interface Modular {
          Mapper<Customer, CustomerView> UPPER = map(Customer.class)
            .to(CustomerView.class)
            .set(CustomerView::name)
            .from(Customer::name, Names::upper);
        }
        """,
        "im.Names",
        "package im; public final class Names { public static String upper(final String n) { return n; } }"
      ),
      "reflect-config.json"
    );
    assertTrue(reflect.contains(whole("im.Names")), reflect);
  }

  @Test
  @DisplayName("the class declaring the chains is registered for lambda serialization, beside a types array")
  void holdersAreLambdaCapturingTypes() {
    final var serialization = file(metadata(List.of()), "serialization-config.json");
    assertTrue(serialization.contains("\"types\": []"), serialization);
    assertTrue(serialization.contains("\"lambdaCapturingTypes\""), serialization);
    assertTrue(serialization.contains("{\"name\": \"im.Mappers\"}"), serialization);
  }

  @Test
  @DisplayName("the processor option names the folder, so a recompilation writes over the same files")
  void theOptionNamesTheFolder() {
    final var files = metadata(List.of("-A" + ImageMetadata.OPTION + "=shop")).keySet();
    assertEquals(
      List.of(
        ImageMetadata.FOLDER + "shop/reflect-config.json",
        ImageMetadata.FOLDER + "shop/serialization-config.json"
      ),
      files.stream().sorted().toList()
    );
  }

  @Test
  @DisplayName("without the option, the folder is named for the classes declaring the chains")
  void theFolderIsNamedForTheHolders() {
    final var one = metadata(List.of()).keySet();
    final var two = metadata(
      List.of(),
      "im.More",
      """
      package im;

      import static io.github.eschizoid.telescope.Telescope.map;

      import io.github.eschizoid.telescope.conversion.Mapper;

      public interface More {
        Mapper<Customer, CustomerView> COPY = map(Customer.class).to(CustomerView.class);
      }
      """
    ).keySet();
    assertEquals(2, one.size(), one.toString());
    assertEquals(2, two.size(), two.toString());
    for (final var path : two) assertFalse(one.contains(path), path + " in " + one);
  }
}
