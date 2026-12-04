package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.util.List;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The README's {@code Invoice} example, compiled as written: a record declaring a {@code @Bridge}
 * mapper field with a renamed field, a field read through a nested object, a field computed from
 * the whole source and a dropped field. The processor must compile every row, and the generated
 * mapper must give what the runtime mapper built from the same rows gives. The hero's order PATCH
 * keeps the properties its one keep row names and sends the version its client read, both paths
 * refuse a stale one before writing anything, and both hand back the order they wrote into, which
 * the handler returns.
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
    final var handler = "return edits.patchInto(orders.findByNumber(number), changes);";
    assertEquals(
      2,
      readme
        .lines()
        .filter(l -> l.strip().equals(handler))
        .count(),
      "README's Spring and Quarkus handlers no longer return what patchInto writes into"
    );
    // A change to a managed entity reaches the database only when a transaction around it commits.
    assertTrue(
      readme.contains("  @Transactional\n  @TelescopePatchMapping("),
      "README's Spring handler is not transactional"
    );
    assertTrue(
      readme.contains("@Transactional\n@TelescopeResponse(to = OrderDto.class)\npublic Order change(@PathParam"),
      "README's Quarkus handler is not transactional"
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
