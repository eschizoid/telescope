package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A chain of nested classes and records is generated, on both paths alike, wherever the generated
 * class can name each of them; a class it cannot name leaves the chain to the runtime path with a
 * note.
 */
class NestedGeneratedTest {

  private static final String HEAD = """
    package all;

    import static io.github.eschizoid.telescope.Telescope.map;
    import static io.github.eschizoid.telescope.Telescope.mapStrict;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import java.util.*;

    """;

  /** What the processor wrote for {@code mappers} over {@code model}, the body of {@code Job}. */
  private static Map<String, String> generated(final String model, final String mappers) {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      ByKindTest.sources(model, mappers, "1")
    );
    assertTrue(compiled.success(), compiled::errorMessages);
    return compiled.generated();
  }

  /** The notes the processor printed for {@code mappers} over {@code model}. */
  private static List<String> notes(final String model, final String mappers) {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      ByKindTest.sources(model, mappers, "1")
    );
    return compiled
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.NOTE)
      .map(d -> d.getMessage(Locale.ROOT))
      .toList();
  }

  private static void ranAlike(final ByKindTest.Said said, final String expected) {
    assertEquals(expected, said.generated());
    assertEquals(expected, said.runtime());
  }

  private static final String SHOP = """
    final class Shop {
      record Order(String id, List<Order.Line> lines, Refund.Line refund) {
        record Line(String sku, int quantity) {}
      }
      static final class Refund {
        record Line(String sku) {}
      }
    }
    record View(String id, List<View.Line> lines, RefundView.Line refund) {
      record Line(String sku, int quantity) {}
    }
    final class RefundView {
      record Line(String sku) {}
    }
    """;

  private static final String SHOP_VIEW = """
      Mapper<Shop.Order, View> VIEW = mapStrict(Shop.Order.class).to(View.class);
    """;

  @Test
  @DisplayName(
    "a chain of nested records is generated, each pair below named with the classes around it, and maps alike on both paths"
  )
  void nestedRecordsAreGenerated() {
    final var generated = generated(SHOP, SHOP_VIEW);
    for (final var name : List.of(
      "all.Job_VIEW",
      "all.Job_VIEW_Shop_Order_LineToView_Line",
      "all.Job_VIEW_Shop_Refund_LineToRefundView_Line"
    ))
      assertTrue(generated.containsKey(name), () -> name + " in " + generated.keySet());
    ranAlike(
      ByKindTest.said(
        SHOP,
        SHOP_VIEW,
        "VIEW.map(new Shop.Order(\"o\", List.of(new Shop.Order.Line(\"A\", 2)), new Shop.Refund.Line(\"R\")))"
      ),
      "View[id=o, lines=[Line[sku=A, quantity=2]], refund=Line[sku=R]]"
    );
    final var runs = ByKindTest.said(SHOP, SHOP_VIEW, "VIEW.explain().generated()");
    assertEquals("true", runs.generated());
    assertEquals("false", runs.runtime());
  }

  private static final String KEY = """
    final class Vault {
      private record Key(String x) {}
      record KeyView(String x) {}
      static Object key() { return new Key("k"); }
    }
    """;

  @Test
  @DisplayName(
    "a private nested class leaves its chain to the runtime path, with a note saying to make it package-private"
  )
  void aPrivateClassStaysAtRunTime() {
    // The chain is held by the class of the private record, which alone can name it.
    final var vault = "";
    final var model = KEY.replace(
      "  static Object key() { return new Key(\"k\"); }\n",
      "  static Object key() { return new Key(\"k\"); }\n" +
        "  static final Mapper<Key, KeyView> KEY = map(Key.class).to(KeyView.class);\n" +
        "  static String run() { return String.valueOf(KEY.map(new Key(\"k\"))); }\n"
    );
    final var notes = notes(model, vault);
    assertTrue(
      notes
        .stream()
        .anyMatch(
          note ->
            note.startsWith(
              "Vault.KEY: no code is generated for this mapper, since all.Vault.Key is private, which generated code" +
                " cannot name or make, so it works out each conversion as it runs, which is slower"
            ) &&
            note.contains("Make Key package-private")
        ),
      notes::toString
    );
    assertFalse(generated(model, vault).containsKey("all.Vault_KEY"));
  }

  @Test
  @DisplayName("an inner class of a generic outer class as a source, and a nested target, are generated and map alike")
  void anInnerClassAsASource() {
    final var model = """
      final class Outer<T> {
        final class Inner {
          public String getText() { return "inner"; }
        }
      }
      final class Views {
        record InnerView(String text) {}
      }
      """;
    final var mappers = """
        @SuppressWarnings("rawtypes")
        Mapper<Outer.Inner, Views.InnerView> INNER = map(Outer.Inner.class).to(Views.InnerView.class);
      """;
    assertTrue(generated(model, mappers).containsKey("all.Job_INNER"));
    final var said = ByKindTest.said(model, mappers, "INNER.map(new Outer<String>().new Inner())");
    ranAlike(said, "InnerView[text=inner]");
  }

  @Test
  @DisplayName(
    "events whose records are nested in their sealed interface are generated, the message mapper, its users and a chain above"
  )
  void nestedEventsAreGenerated() {
    final var model = """
      sealed interface OrderEvent {
        String id();
        record Placed(String id, String sku) implements OrderEvent {}
        record Shipped(String id, String carrier) implements OrderEvent {}
      }
      sealed interface Payload {
        record PlacedPayload(String sku) implements Payload {}
        record ShippedPayload(String carrier) implements Payload {}
      }
      record Message(String key, Payload payload) {}
      record Envelope(String id, OrderEvent event) {}
      record EnvelopeView(String id, Message event) {}
      record Holder(Envelope env) {}
      record HolderView(EnvelopeView env) {}
      """;
    final var mappers = """
        Mapper<OrderEvent.Placed, Payload.PlacedPayload> PLACED = map(OrderEvent.Placed.class).to(Payload.PlacedPayload.class);
        Mapper<OrderEvent.Shipped, Payload.ShippedPayload> SHIPPED = map(OrderEvent.Shipped.class).to(Payload.ShippedPayload.class);
        Mapper<OrderEvent, Message> MESSAGE = map(OrderEvent.class).to(Message.class)
          .set(Message::key).from(OrderEvent::id)
          .set(Message::payload).from(PLACED, SHIPPED);
        Mapper<Envelope, EnvelopeView> ENVELOPE = map(Envelope.class).to(EnvelopeView.class)
          .set(EnvelopeView::event).from(Envelope::event, MESSAGE);
        Mapper<Holder, HolderView> HOLDER = map(Holder.class).to(HolderView.class)
          .set(HolderView::env).from(Holder::env, ENVELOPE);
      """;
    final var generated = generated(model, mappers);
    for (final var name : List.of(
      "all.Job_PLACED",
      "all.Job_SHIPPED",
      "all.Job_MESSAGE",
      "all.Job_ENVELOPE",
      "all.Job_HOLDER"
    )) {
      assertTrue(generated.containsKey(name), () -> name + " in " + generated.keySet());
    }
    assertTrue(
      generated
        .get("all.Job_MESSAGE")
        .contains("case all.OrderEvent.Placed __case0 -> all.Job_PLACED.forward(__case0);"),
      () -> generated.get("all.Job_MESSAGE")
    );
    ranAlike(
      ByKindTest.said(
        model,
        mappers,
        "HOLDER.map(new Holder(new Envelope(\"e\", new OrderEvent.Shipped(\"o-2\", \"DHL\"))))"
      ),
      "HolderView[env=EnvelopeView[id=e, event=Message[key=o-2, payload=ShippedPayload[carrier=DHL]]]]"
    );
  }
}
