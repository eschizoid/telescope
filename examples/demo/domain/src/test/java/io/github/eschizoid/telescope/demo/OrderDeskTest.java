package io.github.eschizoid.telescope.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.demo.api.BankTransferDto;
import io.github.eschizoid.telescope.demo.api.CardDto;
import io.github.eschizoid.telescope.demo.api.ImportTrace;
import io.github.eschizoid.telescope.demo.api.ImportedOrderFromMap;
import io.github.eschizoid.telescope.demo.api.LineChanges;
import io.github.eschizoid.telescope.demo.api.NewLine;
import io.github.eschizoid.telescope.demo.api.NewLineV2;
import io.github.eschizoid.telescope.demo.api.OrderChanges;
import io.github.eschizoid.telescope.demo.api.OrderLineDto;
import io.github.eschizoid.telescope.demo.api.OrderLineV2Dto;
import io.github.eschizoid.telescope.demo.api.PartnerFeed;
import io.github.eschizoid.telescope.demo.api.PlaceOrderV2;
import io.github.eschizoid.telescope.demo.api.RequestMappers;
import io.github.eschizoid.telescope.demo.order.Card;
import io.github.eschizoid.telescope.demo.order.Catalog;
import io.github.eschizoid.telescope.demo.order.Delivery;
import io.github.eschizoid.telescope.demo.order.InMemoryOrders;
import io.github.eschizoid.telescope.demo.order.OrderDesk;
import io.github.eschizoid.telescope.demo.order.OrderLine;
import io.github.eschizoid.telescope.demo.order.OrderMappers;
import io.github.eschizoid.telescope.demo.order.OrderStatus;
import io.github.eschizoid.telescope.demo.order.SampleData;
import io.github.eschizoid.telescope.demo.order.Seller;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The order service's rules and mappers, run on the JVM with no framework around them. */
class OrderDeskTest {

  private static final Clock TODAY = Clock.fixed(Instant.parse("2026-11-12T10:00:00Z"), ZoneOffset.UTC);

  private InMemoryOrders orders;
  private OrderDesk desk;

  @BeforeEach
  void load() {
    orders = new InMemoryOrders();
    final var catalog = new Catalog(Catalog.stock());
    desk = new OrderDesk(
      orders,
      new Seller("Telescope Goods", "GB123456789"),
      TODAY,
      OrderMappers.PLACE.with(catalog),
      OrderMappers.CHANGES.with(catalog)
    );
    SampleData.load(desk, orders);
  }

  @Test
  @DisplayName("the public DTO hides the cost price, the card token and the notes, and totals the lines")
  void thePublicDtoHidesWhatOnlyTheShopSees() {
    final var dto = OrderMappers.DTO.map(desk.get("SO-1001"));
    assertThat(dto.customerName()).isEqualTo("Ada Lovelace");
    assertThat(dto.lines()).containsExactly(
      new OrderLineDto(null, "MUG-01", "Enamel mug", 2, new BigDecimal("12.50")),
      new OrderLineDto(null, "TEE-02", "Logo T-shirt", 1, new BigDecimal("25.00"))
    );
    assertThat(dto.payment()).isEqualTo(new CardDto("VISA", "4242"));
    // 2 x 12.50 + 25.00 = 50.00, less 10%
    assertThat(dto.total()).isEqualByComparingTo("45.00");
    assertThat(dto.placedOn()).isEqualTo(LocalDate.of(2026, 11, 2));
    assertThat(dto.tags()).containsExactly("gift");
  }

  @Test
  @DisplayName("paying reserves a tracking number, and the public view shows it only once the order ships")
  void theTrackingNumberShowsOnlyOnceShipped() {
    desk.pay("SO-1001");
    assertThat(desk.get("SO-1001").getTrackingNumber()).isEqualTo("TRK-1001");
    assertThat(OrderMappers.DTO.map(desk.get("SO-1001")).shipping()).isNull();
    desk.ship("SO-1001");
    final var shipped = OrderMappers.DTO.map(desk.get("SO-1001"));
    assertThat(shipped.status()).isEqualTo(OrderStatus.SHIPPED);
    assertThat(shipped.shipping().trackingNumber()).isEqualTo("TRK-1001");
    assertThat(OrderMappers.DTO.map(desk.get("SO-1002")).payment()).isEqualTo(new BankTransferDto("3000"));
  }

  @Test
  @DisplayName("an unpaid order does not ship, a shipped order is not cancelled, and a paid order is not changed")
  void theLifecycleRefusesWhatARealShopRefuses() {
    assertThatThrownBy(() -> desk.ship("SO-1001"))
      .isInstanceOf(IllegalStateException.class)
      .hasMessage("order SO-1001 is PLACED, and only a PAID order can ship");
    assertThatThrownBy(() -> desk.cancel("SO-1002"))
      .isInstanceOf(IllegalStateException.class)
      .hasMessage("order SO-1002 is SHIPPED and cannot be cancelled");
    desk.pay("SO-1001");
    assertThatThrownBy(() -> desk.pay("SO-1001")).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> desk.change("SO-1001", new OrderChanges(null, "VIP25", null, null, null, null)))
      .isInstanceOf(IllegalStateException.class)
      .hasMessage("order SO-1001 is PAID, and only a PLACED order can change");
    assertThat(desk.cancel("SO-1001").getStatus()).isEqualTo(OrderStatus.CANCELLED);
  }

  @Test
  @DisplayName("version 2 renames fields and writes the date, the money and the status as text")
  void versionTwoRenamesAndFormats() {
    final var v2 = OrderMappers.V2.map(desk.get("SO-1001"));
    assertThat(v2.buyer()).isEqualTo("Ada Lovelace");
    assertThat(v2.status()).isEqualTo("PLACED");
    assertThat(v2.placedOn()).isEqualTo("02.11.2026");
    assertThat(v2.total()).isEqualTo("45.00");
    assertThat(v2.coupon()).isEqualTo("WELCOME10");
    assertThat(v2.tags()).isEqualTo(Set.of("gift"));
    assertThat(v2.lines()).first().isEqualTo(new OrderLineV2Dto("MUG-01", "Enamel mug", 2L, "12.50"));
    assertThat(OrderMappers.V2.map(desk.get("SO-1002")).coupon()).isEqualTo("NONE");
  }

  @Test
  @DisplayName("a PATCH changes only what was sent, and adds a new line through addLine, keeping the lines not sent")
  void aPatchChangesOnlyWhatWasSent() {
    final var order = desk.get("SO-1001");
    final var heldLines = order.getLines();
    final var heldTags = order.getTags();
    desk.change(
      "SO-1001",
      new OrderChanges(null, null, Delivery.EXPRESS, null, null, List.of(new LineChanges(null, "BAG-04", 3)))
    );
    assertThat(order.getDelivery()).isEqualTo(Delivery.EXPRESS);
    assertThat(order.getDiscountCode()).isEqualTo("WELCOME10");
    assertThat(order.isGiftWrap()).isTrue();
    assertThat(order.getInternalNotes()).isEqualTo("Wrap in the blue paper.");
    assertThat(order.getTrackingNumber()).isNull();
    assertThat(order.getLines()).isSameAs(heldLines);
    assertThat(order.getTags()).isSameAs(heldTags).containsExactly("gift");
    assertThat(order.getLines()).extracting(OrderLine::getSku).containsExactly("MUG-01", "TEE-02", "BAG-04");
    assertThat(order.getLines().getLast()).satisfies(line -> {
      assertThat(line.getSku()).isEqualTo("BAG-04");
      assertThat(line.getQuantity()).isEqualTo(3);
      assertThat(line.getUnitPrice()).isEqualByComparingTo("15.00");
      assertThat(line.getOrder()).isSameAs(order);
    });
  }

  @Test
  @DisplayName("a PATCH adding a line with no quantity is refused naming it, and writes nothing")
  void aNewLineNeedsAQuantity() {
    final var order = desk.get("SO-1001");
    final var skus = order.getLines().stream().map(OrderLine::getSku).toList();
    assertThatThrownBy(() ->
      desk.change(
        "SO-1001",
        new OrderChanges(null, null, Delivery.EXPRESS, null, null, List.of(new LineChanges(null, "BAG-04", null)))
      )
    ).isInstanceOfSatisfying(RefusedValueException.class, refused ->
      assertThat(refused.getField()).isEqualTo("lines[0].quantity")
    );
    assertThat(order.getDelivery()).isNotEqualTo(Delivery.EXPRESS);
    assertThat(order.getLines()).extracting(OrderLine::getSku).isEqualTo(skus);
  }

  @Test
  @DisplayName("a PATCH that sends a tag twice stores it once, through addTag, in the list the order holds")
  void aPatchStoresEachTagOnce() {
    final var order = desk.get("SO-1001");
    final var heldTags = order.getTags();
    desk.change("SO-1001", new OrderChanges(null, null, null, null, List.of("rush", "gift", "rush"), null));
    assertThat(order.getTags()).isSameAs(heldTags).containsExactly("rush", "gift");
  }

  @Test
  @DisplayName("a version 2 request maps to the service's request, items converted by hand-written methods")
  void aVersionTwoRequestMapsToPlaceOrder() {
    final var placed = desk.place(
      RequestMappers.V2.map(
        new PlaceOrderV2(
          SampleData.GRACE,
          List.of(new NewLineV2("TEE-02", 2)),
          null,
          false,
          new Card("MC", "5454", "tok_mc"),
          "VIP25",
          Set.of("b2b")
        )
      )
    );
    assertThat(placed.getNumber()).isEqualTo("SO-1003");
    assertThat(placed.getPlacedOn()).isEqualTo(LocalDate.of(2026, 11, 12));
    assertThat(placed.getStatus()).isEqualTo(OrderStatus.PLACED);
    assertThat(placed.getDelivery()).isEqualTo(Delivery.STANDARD);
    assertThat(placed.getTags()).containsExactly("b2b");
    assertThat(placed.getLines())
      .singleElement()
      .satisfies(line -> assertThat(line.getOrder()).isSameAs(placed));
    assertThat(OrderMappers.DTO.map(placed).total()).isEqualByComparingTo("37.50");
  }

  @Test
  @DisplayName(
    "an untyped partner payload binds to a record, converts its text to the request's types and cleans each SKU"
  )
  void anUntypedPayloadImports() {
    final Map<String, Object> payload = Map.of(
      "customerEmail",
      SampleData.ADA,
      "delivery",
      "EXPRESS",
      "giftWrap",
      "true",
      "lines",
      List.of(Map.of("sku", " cap-03 ", "quantity", "4"))
    );
    final var command = RequestMappers.IMPORT.map(ImportedOrderFromMap.fromMap(payload));
    assertThat(command.delivery()).isEqualTo(Delivery.EXPRESS);
    assertThat(command.giftWrap()).isTrue();
    assertThat(command.lines()).containsExactly(new NewLine("CAP-03", 4));
    assertThat(command.tags()).isNull();
    assertThat(OrderMappers.DTO.map(desk.place(command)).total()).isEqualByComparingTo("72.00");
  }

  @Test
  @DisplayName("a line a partner sends with a quantity of 0 maps, and the desk refuses to place it")
  void theDeskRefusesALineOfNoQuantity() {
    final Map<String, Object> payload = Map.of(
      "customerEmail",
      SampleData.ADA,
      "lines",
      List.of(Map.of("sku", "CAP-03", "quantity", "0"))
    );
    final var command = RequestMappers.IMPORT.map(ImportedOrderFromMap.fromMap(payload));
    assertThat(command.lines()).containsExactly(new NewLine("CAP-03", 0));
    assertThatThrownBy(() -> desk.place(command))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessage("line CAP-03 has a quantity of 0");
  }

  @Test
  @DisplayName("a partner's JSON text reads into the same record the map binder builds from the parsed map")
  void thePartnerFeedReadsJsonText() {
    final var json =
      "{\"customerEmail\":\"" +
      SampleData.ADA +
      "\",\"delivery\":\"EXPRESS\",\"giftWrap\":\"true\",\"lines\":[{\"sku\":\"CAP-03\",\"quantity\":\"4\"}]}";
    final Map<String, Object> payload = Map.of(
      "customerEmail",
      SampleData.ADA,
      "delivery",
      "EXPRESS",
      "giftWrap",
      "true",
      "lines",
      List.of(Map.of("sku", "CAP-03", "quantity", "4"))
    );
    assertThat(PartnerFeed.read(json)).isEqualTo(ImportedOrderFromMap.fromMap(payload));
    assertThatThrownBy(() -> PartnerFeed.read("{\"lines\":[]}"))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessageContaining("required key \"customerEmail\"");
    assertThatThrownBy(() -> PartnerFeed.read("{\"customerEmail\":\"a\",\"lines\":[{\"quantity\":4}]}"))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessage("'lines[0].quantity' got 4, not a String, at line 1, column 43");
    assertThat(ImportTrace.of(Map.of("customerEmail", 7))).startsWith("the payload could not be replayed: ");
  }

  @Test
  @DisplayName("the invoice merges the order, the customer, the seller and the totals")
  void theInvoiceMergesFourSources() {
    final var invoice = desk.invoice("SO-1001");
    assertThat(invoice.number()).isEqualTo("SO-1001");
    assertThat(invoice.issuedOn()).isEqualTo(LocalDate.of(2026, 11, 2));
    assertThat(invoice.billTo()).isEqualTo("Ada Lovelace");
    assertThat(invoice.email()).isEqualTo(SampleData.ADA);
    assertThat(invoice.sellerName()).isEqualTo("Telescope Goods");
    assertThat(invoice.sellerVatId()).isEqualTo("GB123456789");
    assertThat(invoice.subtotal()).isEqualByComparingTo("50.00");
    assertThat(invoice.discount()).isEqualByComparingTo("5.00");
    assertThat(invoice.total()).isEqualByComparingTo("45.00");
  }

  @Test
  @DisplayName("a line whose quantity a partner sent under another key is refused, and the trace shows why")
  void theImportTraceShowsAMisspelledKey() {
    final Map<String, Object> payload = Map.of(
      "customerEmail",
      SampleData.ADA,
      "lines",
      List.of(Map.of("sku", "CAP-03", "qty", "4"))
    );
    assertThatThrownBy(() -> RequestMappers.IMPORT.map(ImportedOrderFromMap.fromMap(payload)))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessage(
        "RequestMappers.IMPORT could not make a PlaceOrder: lines[0].quantity (a value is needed here)\n" +
          "\n" +
          "    check(value), in place of map(value), gives every problem at once, each with its place"
      );
    assertThat(ImportTrace.of(payload)).contains("qty=4").contains("ImportedLine[sku=CAP-03, quantity=null]");
  }

  @Test
  @DisplayName("explain says the public mapper runs the code generated for it")
  void explainSaysTheGeneratedCodeRuns() {
    assertThat(OrderMappers.DTO.explain().generated()).isTrue();
    assertThat(OrderMappers.DTO.explain().toString()).endsWith("\n  RUNS AS       generated code");
  }
}
