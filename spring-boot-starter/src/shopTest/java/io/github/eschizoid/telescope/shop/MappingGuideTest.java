package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.Telescope.map;
import static io.github.eschizoid.telescope.shop.ReadmeTest.ROOT;
import static io.github.eschizoid.telescope.shop.ReadmeTest.SHOP;
import static io.github.eschizoid.telescope.shop.ReadmeTest.TESTS;
import static io.github.eschizoid.telescope.shop.ReadmeTest.diagnostics;
import static io.github.eschizoid.telescope.shop.ReadmeTest.replaceOnce;
import static io.github.eschizoid.telescope.shop.ReadmeTest.squashed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.eschizoid.telescope.codegen.ProcessorHarness;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

/**
 * docs/mapping.md held to the shop: every Java block is the shop's code or a test's, and the page
 * shows exactly the messages the processor and the mappers give for the changes it describes, with
 * the shop's package written as {@code com.example.shop}.
 */
class MappingGuideTest {

  private static String guide() throws IOException {
    return Files.readString(ROOT.resolve("docs/mapping.md"));
  }

  @Test
  @DisplayName("every Java block of the mapping guide is code the shop or its tests compile, in order")
  void everyJavaBlockIsCompiled() throws IOException {
    assertBlocksCompiled(guide(), "docs/mapping.md");
  }

  @Test
  @DisplayName("the mapping guide shows every message below, and no other")
  void everyMessageIsTheMappersOwn() throws Exception {
    final var produced = messages();
    final var shown = fences(guide(), "text");
    assertThat(shown).containsExactlyInAnyOrderElementsOf(produced.values());
  }

  @Test
  @DisplayName("the step the guide offers for a number that could lose its value compiles with no error")
  void theNarrowingStepCompiles() throws IOException {
    final var changes = narrowed();
    changes.put("ShippingMappers", mappers ->
      replaceOnce(
        mappers,
        "    .set(ShippingEmail::sender)\n",
        "    .set(ShippingEmail::parcels)\n    .from(Shipment::parcels, Math::toIntExact)\n    .set(ShippingEmail::sender)\n"
      )
    );
    assertThat(diagnostics(changes, List.of(), Diagnostic.Kind.ERROR)).isEmpty();
    assertThat(guide()).contains("`.set(ShippingEmail::parcels).from(Shipment::parcels, Math::toIntExact)`");
  }

  /** The shipment counting its parcels in a long, and the email in an int. */
  private static Map<String, UnaryOperator<String>> narrowed() {
    final var changes = new LinkedHashMap<String, UnaryOperator<String>>();
    changes.put("Shipment", shipment -> replaceOnce(shipment, "  int parcels,\n", "  long parcels,\n"));
    changes.put("ShippingEmail", email -> replaceOnce(email, "  String parcels,\n", "  int parcels,\n"));
    return changes;
  }

  /** Each message the guide shows, by what produces it. */
  private static Map<String, String> messages() throws Exception {
    final var messages = new LinkedHashMap<String, String>();
    error(messages, "a field nothing fills", "Receipt", r ->
      replaceOnce(r, "  BigDecimal total\n", "  BigDecimal total,\n  String giftNote\n")
    );
    error(messages, "a date into text with no set", "ShippingMappers", m ->
      replaceOnce(m, "    .set(ShippingEmail::shippedOn)\n    .from(Shipment::shippedOn, DAY::format)\n", "")
    );
    messages.put("a long into an int", one(diagnostics(narrowed(), List.of(), Diagnostic.Kind.ERROR)));
    error(messages, "a status nobody maps", "Status", s -> replaceOnce(s, "  DELETED,\n", "  DELETED,\n  REFUNDED,\n"));
    error(messages, "a case fitting two", "Card", c ->
      replaceOnce(c, "record Card(String last4)", "record Card(String last4, String email)")
    );
    error(messages, "a case fitting none", "PayPalView", v ->
      replaceOnce(v, "record PayPalView(String email)", "record PayPalView(String email, String payerId)")
    );
    error(messages, "a field filled twice", "OrderMappers", m ->
      replaceOnce(
        m,
        "    .from(Order::total);\n",
        "    .from(Order::total)\n    .set(Receipt::total)\n    .from(Order::total);\n"
      )
    );
    error(messages, "a lambda with a body", "OrderMappers", m ->
      replaceOnce(
        m,
        "    .from(Order::getCustomer, Customer::getName)\n",
        "    .from(order -> { return order.getCustomer().getName(); })\n"
      )
    );
    error(messages, "a forgotten step", "OrderMappers", m ->
      replaceOnce(m, "    .from(Order::getCustomer, Customer::getName)\n", "    .from(Customer::getName)\n")
    );
    error(messages, "a method that is no field", "OrderMappers", m ->
      replaceOnce(
        m,
        "    .set(Receipt::total)\n",
        "    .set(Receipt::toString)\n    .from(Order::getNumber)\n    .set(Receipt::total)\n"
      )
    );
    error(messages, "a private method", "ShippingMappers", m ->
      replaceOnce(m, "Notes::unlessBlank", "ShippingMappers::unlessBlank").replace(
        "    .to(\"orders@shop.example\");\n",
        "    .to(\"orders@shop.example\");\n\n  private static String unlessBlank(final String note) {\n" +
          "    return note.isBlank() ? null : note;\n  }\n"
      )
    );
    error(messages, "orElse(null)", "ShippingMappers", m ->
      replaceOnce(m, ".orElse(\"not tracked\")", ".orElse(null)")
    );
    error(messages, "a mapper not named", "OrderMappers", m ->
      replaceOnce(m, "    .each(Order::getItems, ITEM)\n", "")
    );
    messages.put(
      "a kind no mapper takes",
      one(
        diagnostics(
          Map.of("OrderEvent", e -> replaceOnce(e, "PaymentFailed {", "PaymentFailed, Refunded {")),
          List.of(
            ProcessorHarness.source(
              "io.github.eschizoid.telescope.shop.Refunded",
              """
              package io.github.eschizoid.telescope.shop;
              import java.time.Instant;
              record Refunded(String orderId, Instant at, Actor actor) implements OrderEvent {}
              """
            )
          ),
          Diagnostic.Kind.ERROR
        )
      )
    );
    error(messages, "a kind gaining a property", "PaymentFailed", p ->
      replaceOnce(p, "int attempt)", "int attempt, String gateway)")
    );
    error(messages, "a Format", "ShippingMappers", m ->
      replaceOnce(m, "Money::show", "PRICE::format").replace(
        "  DateTimeFormatter DAY",
        "  java.text.NumberFormat PRICE = java.text.NumberFormat.getCurrencyInstance(java.util.Locale.UK);\n" +
          "  DateTimeFormatter DAY"
      )
    );
    messages.put(
      "an interface source",
      one(
        diagnostics(
          Map.of(),
          List.of(
            ProcessorHarness.source(
              "io.github.eschizoid.telescope.shop.Parcels",
              """
              package io.github.eschizoid.telescope.shop;
              import static io.github.eschizoid.telescope.Telescope.map;
              import io.github.eschizoid.telescope.conversion.Mapper;
              interface Parcels {
                Mapper<Picking, Picked> PICKED = map(Picking.class).to(Picked.class);
              }
              interface Picking { String getSku(); int getQuantity(); }
              """
            )
          ),
          Diagnostic.Kind.ERROR
        )
      )
    );
    messages.put(
      "a nested class",
      one(
        diagnostics(
          Map.of(),
          List.of(
            ProcessorHarness.source(
              "io.github.eschizoid.telescope.shop.Nested",
              """
              package io.github.eschizoid.telescope.shop;
              import static io.github.eschizoid.telescope.Telescope.map;
              import io.github.eschizoid.telescope.conversion.Mapper;
              class Nested {
                static class Inner {
                  static final Mapper<Order, PickList> PICKS = map(Order.class).to(PickList.class);
                }
              }
              """
            )
          ),
          Diagnostic.Kind.NOTE
        )
          .stream()
          .filter(note -> note.startsWith("Inner.PICKS"))
          .toList()
      )
    );
    messages.put(
      "no processor",
      one(
        ReadmeTest.warningsWithoutTheProcessor()
          .stream()
          .filter(w -> w.startsWith("The mapper plain.OrderMappers.RECEIPT"))
          .toList()
      )
    );
    messages.put("an unbound mapper", thrown(() -> OrderMappers.ITEM.map(new CartItem("BAG-04", 3))));
    messages.put(
      "text that is no number",
      thrown(() ->
        map(MappingGuideRunsTest.Typed.class)
          .to(MappingGuideRunsTest.Picking.class)
          .map(new MappingGuideRunsTest.Typed("BAG-04", "three"))
      )
    );
    final var startup = new SpringApplicationBuilder(ShopTest.WithoutPricing.class).web(WebApplicationType.NONE);
    final var refused = new ArrayList<Throwable>();
    assertThatThrownBy(startup::run).satisfies(refused::add);
    var root = refused.getFirst();
    while (root.getCause() != null) root = root.getCause();
    messages.put("a missing bean", root.getMessage());
    messages.replaceAll((what, message) ->
      message
        .replace("io.github.eschizoid.telescope.shop", "com.example.shop")
        .replaceAll("\\bplain\\.", "com.example.shop.")
    );
    return messages;
  }

  private static void error(
    final Map<String, String> messages,
    final String what,
    final String changed,
    final UnaryOperator<String> change
  ) throws IOException {
    messages.put(what, one(diagnostics(Map.of(changed, change), List.of(), Diagnostic.Kind.ERROR)));
  }

  private static String one(final List<String> messages) {
    assertThat(messages).hasSize(1);
    return messages.getFirst();
  }

  private static String thrown(final Runnable call) {
    final var refused = new ArrayList<Throwable>();
    assertThatThrownBy(call::run).satisfies(refused::add);
    return refused.getFirst().getMessage();
  }

  /**
   * The bodies of the fences of {@code language} in {@code page}, with the indentation of a fence
   * inside a list taken off.
   */
  static List<String> fences(final String page, final String language) {
    final var bodies = new ArrayList<String>();
    final var fence = Pattern.compile("(?m)^( *)```" + language + "\\n(.*?)\\n\\1```$", Pattern.DOTALL).matcher(page);
    while (fence.find()) {
      final var indent = fence.group(1);
      bodies.add(
        String.join(
          "\n",
          fence
            .group(2)
            .lines()
            .map(l -> l.startsWith(indent) ? l.substring(indent.length()) : l)
            .toList()
        )
      );
    }
    return bodies;
  }

  /**
   * Each Java block of {@code page}, each part of it between blank lines, is in one source of the
   * shop or its tests, line after line; an ellipsis in a line stands for code it leaves out.
   */
  static void assertBlocksCompiled(final String page, final String name) throws IOException {
    final var sources = new ArrayList<String>();
    for (final var dir : List.of(SHOP, TESTS)) {
      try (Stream<Path> files = Files.list(dir)) {
        for (final var file : files.filter(Files::isRegularFile).sorted().toList()) {
          final var fileName = file.getFileName().toString();
          if (fileName.endsWith("GuideTest.java") || fileName.equals("ReadmeTest.java")) continue;
          sources.add(squashed(Files.readString(file)));
        }
      }
    }
    final var blocks = fences(page, "java");
    assertThat(blocks).as("%s has no Java block", name).isNotEmpty();
    for (final var block : blocks) {
      for (final var part : block.split("\n\\s*\n")) {
        assertThat(sources)
          .as("%s shows code that no source of the shop holds in this order:\n%s", name, part)
          .anyMatch(source -> inOrder(part.lines().toList(), source));
      }
    }
  }

  private static boolean inOrder(final List<String> lines, final String text) {
    var at = 0;
    for (final var line : lines) {
      for (final var code : squashed(line).split("…")) {
        if (code.isEmpty() || code.chars().allMatch(c -> c == '}')) continue;
        final var found = text.indexOf(code, at);
        if (found < 0) return false;
        at = found + code.length();
      }
    }
    return true;
  }
}
