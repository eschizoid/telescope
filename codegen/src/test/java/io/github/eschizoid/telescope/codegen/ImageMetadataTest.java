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
 * The native-image metadata the processor writes for the chains and updaters of a compilation: the
 * classes their pairs reach registered whole, the classes their words name, and the classes
 * declaring them for lambda serialization, in a folder named for those classes.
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
      Updater<Change, Order> CHANGE = apply(Change.class).to(Order.class);
    }
    """;

  private static Map<String, String> metadata(final String... extra) {
    final var sources = new ArrayList<JavaFileObject>();
    sources.add(ProcessorHarness.source("im.Mappers", HOLDER));
    sources.add(
      ProcessorHarness.source(
        "im.Order",
        """
        package im;
        public class Order {
          private String number;
          private Customer customer;
          private java.util.List<Line> lines = new java.util.ArrayList<>();
          private Status status;
          private Payment payment;
          public String getNumber() { return number; }
          public void setNumber(final String v) { number = v; }
          public Customer getCustomer() { return customer; }
          public void setCustomer(final Customer v) { customer = v; }
          public java.util.List<Line> getLines() { return lines; }
          public Status getStatus() { return status; }
          public void setStatus(final Status v) { status = v; }
          public Payment getPayment() { return payment; }
          public void setPayment(final Payment v) { payment = v; }
        }
        """
      )
    );
    sources.add(ProcessorHarness.source("im.Customer", "package im; public record Customer(String name) {}"));
    sources.add(ProcessorHarness.source("im.Line", "package im; public record Line(String sku, int quantity) {}"));
    sources.add(ProcessorHarness.source("im.Status", "package im; public enum Status { PLACED, PAID }"));
    sources.add(
      ProcessorHarness.source("im.Payment", "package im; public sealed interface Payment permits Card, Cash {}")
    );
    sources.add(
      ProcessorHarness.source("im.Card", "package im; public record Card(String last4) implements Payment {}")
    );
    sources.add(ProcessorHarness.source("im.Cash", "package im; public record Cash() implements Payment {}"));
    sources.add(
      ProcessorHarness.source(
        "im.OrderView",
        "package im; public record OrderView(String code, Customer customer, java.util.List<Line> lines) {}"
      )
    );
    sources.add(ProcessorHarness.source("im.Change", "package im; public record Change(Status status) {}"));
    sources.add(
      ProcessorHarness.source(
        "im.Codes",
        "package im; public final class Codes { public static String code(final String n) { return n; } }"
      )
    );
    for (var i = 0; i < extra.length; i += 2) sources.add(ProcessorHarness.source(extra[i], extra[i + 1]));
    final var compilation = ProcessorHarness.compile(
      List.of(new BridgeProcessor()),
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
    "every record, bean, enum and sealed case the pairs reach is registered whole, through fields, getters and lists"
  )
  void reachedClassesAreRegisteredWhole() {
    final var reflect = file(metadata(), "reflect-config.json");
    for (final var name : new String[] {
      "im.Order",
      "im.OrderView",
      "im.Customer",
      "im.Line",
      "im.Status",
      "im.Payment",
      "im.Card",
      "im.Cash",
      "im.Change",
    })
      assertTrue(reflect.contains(whole(name)), name + " in " + reflect);
  }

  @Test
  @DisplayName("a class a word names is registered whole, and the JDK is not walked into")
  void namedClassesAreRegistered() {
    final var reflect = file(metadata(), "reflect-config.json");
    assertTrue(reflect.contains(whole("im.Codes")), reflect);
    assertFalse(reflect.contains("\"java."), reflect);
  }

  @Test
  @DisplayName("the class declaring the chains is registered for lambda serialization, beside a types array")
  void holdersAreLambdaCapturingTypes() {
    final var serialization = file(metadata(), "serialization-config.json");
    assertTrue(serialization.contains("\"types\": []"), serialization);
    assertTrue(serialization.contains("\"lambdaCapturingTypes\""), serialization);
    assertTrue(serialization.contains("{\"name\": \"im.Mappers\"}"), serialization);
  }

  @Test
  @DisplayName("the folder is named for the classes declaring the chains, so two compilations keep their own files")
  void theFolderIsNamedForTheHolders() {
    final var one = metadata().keySet();
    final var two = metadata(
      "im.More",
      """
      package im;

      import static io.github.eschizoid.telescope.Telescope.map;

      import io.github.eschizoid.telescope.conversion.Mapper;

      public interface More {
        Mapper<Customer, Customer> COPY = map(Customer.class).to(Customer.class);
      }
      """
    ).keySet();
    assertEquals(2, one.size(), one.toString());
    assertEquals(2, two.size(), two.toString());
    for (final var path : two) assertFalse(one.contains(path), path + " in " + one);
  }
}
