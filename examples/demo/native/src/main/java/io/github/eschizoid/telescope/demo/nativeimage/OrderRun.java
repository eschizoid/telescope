package io.github.eschizoid.telescope.demo.nativeimage;

import static io.github.eschizoid.telescope.Edit.over;
import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Checked;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Problem;
import io.github.eschizoid.telescope.demo.api.BankTransferDto;
import io.github.eschizoid.telescope.demo.api.CardDto;
import io.github.eschizoid.telescope.demo.api.ImportTrace;
import io.github.eschizoid.telescope.demo.api.ImportedOrder;
import io.github.eschizoid.telescope.demo.api.ImportedOrderFromMap;
import io.github.eschizoid.telescope.demo.api.ItemsV2;
import io.github.eschizoid.telescope.demo.api.LineChanges;
import io.github.eschizoid.telescope.demo.api.NewLine;
import io.github.eschizoid.telescope.demo.api.NewLineV2;
import io.github.eschizoid.telescope.demo.api.OrderChanges;
import io.github.eschizoid.telescope.demo.api.OrderDtoTelescope;
import io.github.eschizoid.telescope.demo.api.OrderLineV2Dto;
import io.github.eschizoid.telescope.demo.api.PartnerFeed;
import io.github.eschizoid.telescope.demo.api.PlaceOrder;
import io.github.eschizoid.telescope.demo.api.PlaceOrderV2;
import io.github.eschizoid.telescope.demo.api.RequestMappers;
import io.github.eschizoid.telescope.demo.order.Card;
import io.github.eschizoid.telescope.demo.order.Catalog;
import io.github.eschizoid.telescope.demo.order.Delivery;
import io.github.eschizoid.telescope.demo.order.InMemoryOrders;
import io.github.eschizoid.telescope.demo.order.Order;
import io.github.eschizoid.telescope.demo.order.OrderDesk;
import io.github.eschizoid.telescope.demo.order.OrderMappers;
import io.github.eschizoid.telescope.demo.order.OrderStatus;
import io.github.eschizoid.telescope.demo.order.SampleData;
import io.github.eschizoid.telescope.demo.order.Seller;
import io.github.eschizoid.telescope.jackson.TelescopeJson;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A day at the shop in one process, in two parts. The first runs the order service: it takes a
 * partner's feed, a version 2 order and a PATCH, takes an order through payment and shipping, and
 * publishes its views and an invoice. The second is native coverage beyond the service: shapes the
 * native-image gate has to carry that the service itself does not use, such as runtime mappers onto
 * a bean's setters or a builder, a generic payload read by a step, a renamed list converted at run
 * time, {@code check} naming two values, an updater matching a slot by its id, and {@code explain}
 * and {@code trace}, each over a small type of this module. Every step checks its answer and the
 * run exits non-zero if any is wrong.
 *
 * <p>Built as a GraalVM native image, this is the native-image gate in CI. Each step leans on a
 * different piece of what an image has to carry: generated code found through {@code StackWalker}
 * and {@code ServiceLoader}, method references read back through {@code SerializedLambda}, and
 * runtime mappers that reach accessors through method handles. telescope-codegen writes the
 * metadata of every chain and updater it compiles; {@code reflect-config.json} and {@code
 * serialization-config.json} beside this class register only what the chains built in this class's
 * methods need, and the steps that say "no registration" register nothing by hand.
 */
public final class OrderRun {

  // Set inside a native image, at build time and at run time, and absent on a JVM.
  private static final boolean IN_IMAGE = System.getProperty("org.graalvm.nativeimage.imagecode") != null;

  private static final Clock TODAY = Clock.fixed(Instant.parse("2026-11-12T10:00:00Z"), ZoneOffset.UTC);
  private static final Address ADA_HOME = new Address("12 St James's Square", "London", "SW1Y 4JH");

  private OrderRun() {}

  public static void main(final String[] args) {
    final var results = run();
    System.out.println();
    System.out.println("=== a day at the shop (" + runtime() + ") ===");
    var failures = 0;
    for (final var result : results) {
      System.out.println(
        (result.passed() ? "PASS  " : "FAIL  ") + result.step() + (result.passed() ? "" : "  — " + result.detail())
      );
      if (!result.passed()) failures++;
    }
    System.out.println();
    System.out.println(
      failures == 0 ? "ALL " + results.size() + " STEPS PASSED" : failures + " of " + results.size() + " STEPS FAILED"
    );
    System.exit(failures == 0 ? 0 : 1);
  }

  /** Runs every step and reports each, whether it passed or not. */
  public static List<Result> run() {
    final var results = new ArrayList<Result>();
    // The order service, over its own generated mappers.
    results.add(step("the public view hides what only the shop sees, through OrderMappers.DTO", OrderRun::publicView));
    results.add(step("the order list, through OrderMappers.SUMMARY", OrderRun::orderList));
    results.add(step("the back office's dashboard rows, through OrderMappers.ROW", OrderRun::dashboardRows));
    results.add(step("version 2 renames fields and writes the date and money as text", OrderRun::versionTwoView));
    results.add(step("a version 2 request maps forward and back, with no registration", OrderRun::versionTwoRequest));
    results.add(
      step("version 2 items convert through a method the generated code calls by name", OrderRun::versionTwoItems)
    );
    results.add(
      step("a new order is priced from the catalog and its lines added through addLine", OrderRun::placeOrder)
    );
    results.add(step("a PATCH changes only what it sends, written into the entity in place", OrderRun::patchOrder));
    results.add(step("an order is paid and shipped, and only then shows its tracking number", OrderRun::lifecycle));
    results.add(
      step("a partner's untyped payload binds through the generated @FromMap binder", OrderRun::partnerImport)
    );
    results.add(
      step("the import trace finds each line's generated binder through ServiceLoader", OrderRun::importTrace)
    );
    results.add(
      step(
        "a partner's JSON text reads through the binder @FromJson generates, as the runtime one reads it",
        OrderRun::partnerJson
      )
    );
    results.add(
      step(
        "a carrier's scan reads from JSON through its generated binder, its record registered nowhere",
        OrderRun::carrierScan
      )
    );
    results.add(step("an invoice merges the order, the customer, the seller and the totals", OrderRun::invoice));
    results.add(step("orders waiting to ship are counted through a bean getter", OrderRun::countWaiting));
    results.add(step("a navigator reads and updates the public view", OrderRun::navigator));
    // Native coverage beyond the service: shapes the gate carries that the service does not use.
    results.add(step("the carrier's city is written in capitals through a record path", OrderRun::capitalCity));
    results.add(step("a shipment notice is mapped at run time, record to record", OrderRun::shipmentNotice));
    results.add(step("a warehouse ticket is mapped at run time onto a bean's setters", OrderRun::warehouseTicket));
    results.add(step("a carrier label is mapped at run time through a builder", OrderRun::carrierLabel));
    results.add(step("check names a count typed as a word, and accepts what map makes", OrderRun::shelfCheck));
    results.add(step("check names both counts typed as words at once", OrderRun::stockCheck));
    results.add(step("check converts a renamed enum as one of the same name", OrderRun::stateCheck));
    results.add(step("a parcel converts through the code generated for its chain", OrderRun::parcelView));
    results.add(step("a pick list is cleaned by navigator paths alone, with no registration", OrderRun::pickList));
    results.add(step("a shelf tag converts through the mapper generated from its chain", OrderRun::shelfTag));
    results.add(
      step("a carrier webhook's generic payload is read as the class its type argument names", OrderRun::webhook)
    );
    results.add(step("a restocking batch converts at run time, its renamed list through a step", OrderRun::restocking));
    results.add(step("an updater changes the slot a change names by its id, and keeps the rest", OrderRun::rackUpdate));
    results.add(step("explain says how a mapper runs, and a trace shows each value it gave", OrderRun::explainTrace));
    results.add(
      step("a class registered nowhere is refused by name in the image, never read as empty", OrderRun::crateRefused)
    );
    results.add(
      step(
        "a shelf is restocked through a generated edit mapper bound to its service, with no registration",
        OrderRun::shelfRestock
      )
    );
    return results;
  }

  private static OrderDesk openShop() {
    final var orders = new InMemoryOrders();
    // No container here: the edit mappers are bound to the catalog by hand.
    final var catalog = new Catalog(Catalog.stock());
    final var desk = new OrderDesk(
      orders,
      new Seller("Telescope Goods Ltd", "GB123456789"),
      TODAY,
      OrderMappers.PLACE.with(catalog),
      OrderMappers.CHANGES.with(catalog)
    );
    SampleData.load(desk, orders);
    return desk;
  }

  private static void publicView() {
    final var desk = openShop();
    final var placed = OrderMappers.DTO.map(desk.get("SO-1001"));
    expect(placed.customerName().equals("Ada Lovelace"), "customer name: " + placed.customerName());
    expect(placed.total().compareTo(new BigDecimal("45.00")) == 0, "total: " + placed.total());
    expect(placed.shipping() == null, "a placed order shows a tracking number: " + placed.shipping());
    expect(new CardDto("VISA", "4242").equals(placed.payment()), "payment: " + placed.payment());
    expect(!placed.toString().contains("tok_visa_4242"), "the card token leaked: " + placed);
    final var shipped = OrderMappers.DTO.map(desk.get("SO-1002"));
    expect(shipped.shipping().trackingNumber().equals("TRK-1002"), "tracking: " + shipped.shipping());
    expect(new BankTransferDto("3000").equals(shipped.payment()), "payment: " + shipped.payment());
  }

  private static void orderList() {
    final var summaries = openShop().list().stream().map(OrderMappers.SUMMARY::map).toList();
    expect(summaries.size() == 2, "summaries: " + summaries);
    expect(summaries.get(1).status() == OrderStatus.SHIPPED, "second status: " + summaries.get(1));
    expect(summaries.get(1).total().compareTo(new BigDecimal("18.00")) == 0, "second total: " + summaries.get(1));
  }

  private static void dashboardRows() {
    final var rows = openShop().list().stream().map(OrderMappers.ROW::map).toList();
    expect(rows.size() == 2, "rows: " + rows);
    expect(rows.get(0).customerName().equals("Ada Lovelace"), "first customer: " + rows.get(0));
    expect(rows.get(0).tags().equals(List.of("gift")), "first tags: " + rows.get(0));
    expect(rows.get(1).delivery() == Delivery.EXPRESS, "second delivery: " + rows.get(1));
  }

  private static void versionTwoView() {
    final var v2 = OrderMappers.V2.map(openShop().get("SO-1001"));
    expect(v2.buyer().equals("Ada Lovelace"), "buyer: " + v2.buyer());
    expect(v2.placedOn().equals("02.11.2026"), "placedOn: " + v2.placedOn());
    expect(v2.total().equals("45.00"), "total: " + v2.total());
    expect(v2.status().equals("PLACED"), "status: " + v2.status());
    expect(v2.tags().equals(Set.of("gift")), "tags: " + v2.tags());
    expect(new OrderLineV2Dto("MUG-01", "Enamel mug", 2L, "12.50").equals(v2.lines().get(0)), "line: " + v2.lines());
  }

  private static PlaceOrderV2 versionTwoOrder() {
    return new PlaceOrderV2(
      SampleData.GRACE,
      List.of(new NewLineV2("TEE-02", 2)),
      Delivery.EXPRESS,
      false,
      new Card("MC", "5454", "tok_mc"),
      "VIP25",
      Set.of("b2b")
    );
  }

  // PlaceOrderV2 and PlaceOrder are registered only by the metadata the processor writes for the
  // chains that reach them.
  private static void versionTwoRequest() {
    final var request = versionTwoOrder();
    final var command = RequestMappers.V2.map(request);
    expect(command.customerEmail().equals(SampleData.GRACE), "customerEmail: " + command.customerEmail());
    expect(command.lines().equals(List.of(new NewLine("TEE-02", 2))), "lines: " + command.lines());
    expect(command.tags().equals(List.of("b2b")), "tags: " + command.tags());
    final var back = VersionTwoMappers.REQUEST.map(command);
    expect(request.equals(back), "back: " + back);
  }

  // Each item converts through V2_LINE, which the generated code calls directly, so no method
  // reference of the word is read back and none needs a serialization registration.
  private static void versionTwoItems() {
    expect(RequestMappers.V2.explain().generated(), "the version 2 mapper is not on the generated path");
    final var desk = openShop();
    final var placed = desk.place(RequestMappers.V2.map(versionTwoOrder()));
    expect(placed.getNumber().equals("SO-1003"), "number: " + placed.getNumber());
    expect(
      OrderMappers.DTO.map(placed).total().compareTo(new BigDecimal("37.50")) == 0,
      "total: " + OrderMappers.DTO.map(placed).total()
    );
  }

  private static void placeOrder() {
    final var placed = openShop().place(
      new PlaceOrder(SampleData.ADA, List.of(new NewLine("BAG-04", 2)), null, false, null, null, List.of("tote"))
    );
    expect(placed.getLines().size() == 1, "lines: " + placed.getLines().size());
    final var line = placed.getLines().get(0);
    expect(line.getOrder() == placed, "the line does not point back at its order");
    expect(line.getCostPrice().compareTo(new BigDecimal("5.00")) == 0, "cost: " + line.getCostPrice());
    expect(placed.getDelivery() == Delivery.STANDARD, "delivery: " + placed.getDelivery());
    expect(placed.getTags().equals(List.of("tote")), "tags: " + placed.getTags());
  }

  private static void patchOrder() {
    final var desk = openShop();
    final var order = desk.get("SO-1001");
    final var lines = order.getLines();
    desk.change(
      "SO-1001",
      new OrderChanges(null, null, Delivery.EXPRESS, null, null, List.of(new LineChanges(null, "CAP-03", 3)))
    );
    expect(order.getLines() == lines, "the managed list of lines was replaced");
    expect(
      order.getLines().size() == 3 && order.getLines().getLast().getSku().equals("CAP-03"),
      "the new line was not added beside the lines not sent"
    );
    expect(order.getLines().getLast().getOrder() == order, "the new line does not point back at its order");
    expect(order.getDelivery() == Delivery.EXPRESS, "delivery: " + order.getDelivery());
    expect("WELCOME10".equals(order.getDiscountCode()), "the discount code was lost: " + order.getDiscountCode());
    expect(
      "Wrap in the blue paper.".equals(order.getInternalNotes()),
      "the notes were lost: " + order.getInternalNotes()
    );
  }

  private static void lifecycle() {
    final var desk = openShop();
    desk.pay("SO-1001");
    expect(OrderMappers.DTO.map(desk.get("SO-1001")).shipping() == null, "a paid order shows its tracking number");
    try {
      desk.cancel("SO-1002");
      throw new AssertionError("a shipped order was cancelled");
    } catch (final IllegalStateException refused) {
      expect(refused.getMessage().contains("SHIPPED"), "refusal: " + refused.getMessage());
    }
    final var shipped = OrderMappers.DTO.map(desk.ship("SO-1001"));
    expect(shipped.shipping() != null && "TRK-1001".equals(shipped.shipping().trackingNumber()), "shipped: " + shipped);
  }

  private static Map<String, Object> partnerPayload(final String quantityKey) {
    return partnerPayload(quantityKey, "CAP-03");
  }

  private static Map<String, Object> partnerPayload(final String quantityKey, final String sku) {
    return Map.of(
      "customerEmail",
      SampleData.ADA,
      "delivery",
      "EXPRESS",
      "giftWrap",
      "true",
      "lines",
      List.of(Map.of("sku", sku, quantityKey, "4"))
    );
  }

  private static void partnerImport() {
    // The SKU arrives typed by hand; the line's mapper cleans it.
    final var command = RequestMappers.IMPORT.map(ImportedOrderFromMap.fromMap(partnerPayload("quantity", " cap-03 ")));
    expect(command.delivery() == Delivery.EXPRESS, "delivery: " + command.delivery());
    expect(command.giftWrap(), "giftWrap was not read as true");
    expect(command.lines().equals(List.of(new NewLine("CAP-03", 4))), "lines: " + command.lines());
    final var total = OrderMappers.DTO.map(openShop().place(command)).total();
    expect(total.compareTo(new BigDecimal("72.00")) == 0, "total: " + total);
  }

  private static void partnerJson() {
    final var imported = PartnerFeed.read(
      "{\"customerEmail\":\"" +
        SampleData.ADA +
        "\",\"delivery\":\"EXPRESS\",\"giftWrap\":\"true\",\"lines\":[{\"sku\":\"CAP-03\",\"quantity\":\"4\"}]}"
    );
    expect(imported.equals(ImportedOrderFromMap.fromMap(partnerPayload("quantity"))), "imported: " + imported);
    final var bad = "{\"customerEmail\":\"a\",\"lines\":[{\"quantity\":4}]}";
    try {
      PartnerFeed.read(bad);
      expect(false, "a number where the feed promises text was read");
    } catch (final IllegalArgumentException refused) {
      expect(refused.getMessage().startsWith("'lines[0].quantity' got 4, not a String"), refused.getMessage());
      try {
        TelescopeJson.fromJson(ImportedOrder.class).read(bad);
        expect(false, "the runtime binder read what the generated one refused");
      } catch (final IllegalArgumentException runtime) {
        expect(runtime.getMessage().equals(refused.getMessage()), "the runtime binder says " + runtime.getMessage());
      }
    }
  }

  private static void carrierScan() {
    final var scan = CarrierScanFromJson.BINDER.read(
      "{\"trackingNumber\":\"TRK-1001\",\"city\":\"Leeds\",\"attempt\":2,\"device\":{\"id\":7}}"
    );
    expect(scan.equals(new CarrierScan("TRK-1001", "Leeds", 2)), "scan: " + scan);
    try {
      CarrierScanFromJson.BINDER.read("{\"attempt\":2.5}");
      expect(false, "a fraction was read into an int");
    } catch (final IllegalArgumentException refused) {
      expect(refused.getMessage().equals("'attempt' got 2.5, not an int, at line 1, column 12"), refused.getMessage());
    }
  }

  private static void importTrace() {
    final var good = ImportTrace.of(partnerPayload("quantity"));
    expect(good.contains("ImportedLine[sku=CAP-03, quantity=4]"), "the line was not built by its binder: " + good);
    final var misspelled = ImportTrace.of(partnerPayload("qty"));
    expect(
      misspelled.contains("ImportedLine[sku=CAP-03, quantity=null]"),
      "the trace hides the misspelled key: " + misspelled
    );
  }

  private static void invoice() {
    final var invoice = openShop().invoice("SO-1001");
    expect(
      invoice.billTo().equals("Ada Lovelace") && invoice.sellerVatId().equals("GB123456789"),
      "invoice: " + invoice
    );
    expect(invoice.subtotal().compareTo(new BigDecimal("50.00")) == 0, "subtotal: " + invoice.subtotal());
    expect(invoice.discount().compareTo(new BigDecimal("5.00")) == 0, "discount: " + invoice.discount());
  }

  private static void countWaiting() {
    final Telescope<Order, OrderStatus> status = Telescope.ofBean(Order.class).field(Order::getStatus);
    final var waiting = openShop()
      .list()
      .stream()
      .filter(order -> status.read(order) == OrderStatus.PLACED)
      .count();
    expect(waiting == 1, "waiting: " + waiting);
  }

  private static void navigator() {
    final var dto = OrderMappers.DTO.map(openShop().get("SO-1002"));
    final String tracking = OrderDtoTelescope.of().shipping().trackingNumber().read(dto);
    expect("TRK-1002".equals(tracking), "tracking: " + tracking);
    final var shouted = OrderDtoTelescope.of().customerName().update(dto, String::toUpperCase);
    expect(shouted.customerName().equals("GRACE HOPPER") && shouted.number().equals("SO-1002"), "update: " + shouted);
  }

  private static Shipment shipment() {
    return new Shipment("SO-1001", "Ada Lovelace", ADA_HOME, Delivery.EXPRESS);
  }

  private static void capitalCity() {
    final var city = Telescope.of(Shipment.class).field(Shipment::address).field(Address::city);
    final var labelled = city.update(shipment(), String::toUpperCase);
    expect("LONDON".equals(city.read(labelled)), "city: " + labelled.address());
    expect(
      labelled.address().postcode().equals("SW1Y 4JH") && labelled.delivery() == Delivery.EXPRESS,
      "lost: " + labelled
    );
  }

  private static void shipmentNotice() {
    final var notice = map(Shipment.class).to(ShipmentNotice.class).map(shipment());
    expect(notice.recipient().equals("Ada Lovelace") && notice.address().equals(ADA_HOME), "notice: " + notice);
    expect(notice.delivery() == Delivery.EXPRESS, "delivery: " + notice.delivery());
  }

  private static void warehouseTicket() {
    final var ticket = map(Shipment.class).to(WarehouseTicket.class).map(shipment());
    expect(
      ticket.getOrderNumber().equals("SO-1001") && ticket.getAddress().equals(ADA_HOME),
      "ticket: " + ticket.getOrderNumber()
    );
    expect(ticket.getDelivery() == Delivery.EXPRESS, "delivery: " + ticket.getDelivery());
  }

  private static void carrierLabel() {
    final var label = map(Shipment.class).to(CarrierLabel.class).map(shipment());
    expect(
      label.getRecipient().equals("Ada Lovelace") && label.getAddress().city().equals("London"),
      "label: " + label.getRecipient()
    );
  }

  private static void parcelView() {
    final var view = WarehouseMappers.PARCEL.map(new Parcel("SO-1001", 820));
    expect(new ParcelView("SO-1001", 820).equals(view), "view: " + view);
    expect(WarehouseMappers.PARCEL.explain().generated(), "the parcel mapper is not on the generated path");
  }

  // check runs the conversion the runtime path builds from the chain's words, over StockLine and
  // StockLevel, which the processor's metadata registers.
  private static void stockCheck() {
    final var refused = WarehouseMappers.LEVEL.check(new StockLine("mug-01", "twelve", "two"));
    expect(
      refused.equals(
        new Checked.Refused<>(List.of(new Problem("count", "not a number"), new Problem("reserved", "not a number")))
      ),
      "refused: " + refused
    );
    final var accepted = WarehouseMappers.LEVEL.check(new StockLine("mug-01", "12", "2"));
    expect(accepted.equals(new Checked.Accepted<>(new StockLevel("mug-01", 12, 2))), "accepted: " + accepted);
  }

  // The level is filled from a property of another name and another enum, which check converts by
  // constant name through the runtime path, over the enums the processor's metadata registers.
  private static void stateCheck() {
    final var refused = WarehouseMappers.STATE.check(new ShelfStatus("mug-01", "twelve", Fill.FULL));
    expect(refused.equals(new Checked.Refused<>(List.of(new Problem("count", "not a number")))), "refused: " + refused);
    final var accepted = WarehouseMappers.STATE.check(new ShelfStatus("mug-01", "12", Fill.LOW));
    expect(accepted.equals(new Checked.Accepted<>(new ShelfState("mug-01", 12, Level.LOW))), "accepted: " + accepted);
  }

  // PickList and Pick have no reflection registration, so each fused record level has to be rebuilt
  // through the navigators' own generated setters.
  private static void pickList() {
    final var forScanner = Telescope.all(
      over(PickListTelescope.of().orderNumber(), String::strip),
      over(PickListTelescope.of().picks().each().sku(), String::toUpperCase),
      over(PickListTelescope.of().picks().each().bin(), (final String bin) -> "BIN-" + bin)
    );
    final var cleaned = forScanner.apply(
      new PickList(" SO-1001 ", List.of(new Pick("mug-01", 2, "A4"), new Pick("tee-02", 1, "C1")))
    );
    final var expected = new PickList(
      "SO-1001",
      List.of(new Pick("MUG-01", 2, "BIN-A4"), new Pick("TEE-02", 1, "BIN-C1"))
    );
    expect(expected.equals(cleaned), "pick list: " + cleaned);
  }

  // A chain reads none of its words on the generated path inside an image, so the chain's class
  // needs no serialization registration.
  private static void shelfTag() {
    final var shelf = new Shelf();
    shelf.setSku("mug-01");
    shelf.setCount(12);
    shelf.setBin("A4");
    final var tag = WarehouseMappers.TAG.map(shelf);
    expect(new ShelfTag("mug-01", 12, "A4").equals(tag), "tag: " + tag);
    expect(WarehouseMappers.TAG.explain().generated(), "the tag mapper is not on the generated path");
    final var lambdaTag = WarehouseMappers.LAMBDA_TAG.map(shelf);
    expect(new ShelfTag("MUG-01", 12, "A4-12").equals(lambdaTag), "lambda tag: " + lambdaTag);
    expect(WarehouseMappers.LAMBDA_TAG.explain().generated(), "the lambda tag mapper is not on the generated path");
  }

  // check runs the conversion the runtime path builds from the chain's words, over the classes the
  // processor's metadata registers, the chain's class for its method references included.
  private static void shelfCheck() {
    final var counted = new ShelfCount("mug-01", "12", "A4");
    final var accepted = WarehouseMappers.COUNTED.check(counted);
    expect(accepted.equals(new Checked.Accepted<>(WarehouseMappers.COUNTED.map(counted))), "accepted: " + accepted);
    final var refused = WarehouseMappers.COUNTED.check(new ShelfCount("mug-01", "twelve", "A4"));
    expect(refused.equals(new Checked.Refused<>(List.of(new Problem("count", "not a number")))), "refused: " + refused);
  }

  // Envelope declares its payload with a type variable; each chain is told the type argument, and
  // reads the payload in a lambda, since a method reference taking a type variable says no type a
  // step can check. The chains are built here, on the runtime path.
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static void webhook() {
    final Class<Envelope<TrackingCode>> codesOf = (Class) Envelope.class;
    final Class<Envelope<String>> eventsOf = (Class) Envelope.class;
    final var codes = map(codesOf)
      .to(Notice.class)
      .set(Notice::text)
      .from(envelope -> envelope.payload().code());
    final var events = map(eventsOf)
      .to(Notice.class)
      .set(Notice::text)
      .from(envelope -> "carrier: " + envelope.payload());
    final var code = codes.map(new Envelope<>(new TrackingCode("TRK-20481")));
    expect(new Notice("TRK-20481").equals(code), "code: " + code);
    final var event = events.map(new Envelope<>("out for delivery"));
    expect(new Notice("carrier: out for delivery").equals(event), "event: " + event);
    try {
      ((Mapper) events).map(new Envelope<>(5));
      throw new AssertionError("a number was handed to the lambda that takes text");
    } catch (final ClassCastException refused) {
      expect(
        refused.getMessage() != null && refused.getMessage().contains("java.lang.String"),
        "the refusal does not name the class the lambda takes: " + refused.getMessage()
      );
    }
  }

  // Built here, the chains run on the runtime path, so Batch and BatchLines are registered by hand.
  // The lines below them are handed across as the steps give them, so nothing opens them. The steps
  // are named by chains the processor compiles, whose metadata registers their classes and, by
  // name,
  // the classes their signatures name, which reading a step back loads.
  private static void restocking() {
    final var lines = map(Batch.class).to(BatchLines.class).set(BatchLines::items).from(Batch::items, ItemsV2::lines);
    final var back = map(BatchLines.class)
      .to(Batch.class)
      .set(Batch::items)
      .from(BatchLines::items, VersionTwoMappers::items);
    expect(!lines.explain().generated(), "the batch mapper is not on the runtime path: " + lines.explain());
    final var batch = new Batch("R-7", List.of(new NewLineV2("MUG-01", 24), new NewLineV2("BAG-04", 12)));
    final var converted = lines.map(batch);
    expect(
      new BatchLines("R-7", List.of(new NewLine("MUG-01", 24), new NewLine("BAG-04", 12))).equals(converted),
      "lines: " + converted
    );
    expect(batch.equals(back.map(converted)), "back: " + back.map(converted));
  }

  // Rack, Slot and the changes are registered only by the processor's metadata, and the updaters
  // run
  // their generated code.
  private static void rackUpdate() {
    final var rack = new Rack();
    rack.getSlots().add(slot(1L, "MUG-01", 24));
    rack.getSlots().add(slot(2L, "BAG-04", 12));
    final var slots = rack.getSlots();
    final var first = slots.get(0);
    RackEdits.RACK.update(rack, new RackChanges(List.of(new SlotChange(2L, null, 5))));
    expect(rack.getSlots() == slots && slots.size() == 2, "the rack's slots were replaced: " + slots.size());
    expect(slots.get(0) == first && first.getCount() == 24, "the slot not sent changed: " + first.getCount());
    expect(
      slots.get(1).getCount() == 5 && "BAG-04".equals(slots.get(1).getSku()),
      "slot 2: " + slots.get(1).getCount()
    );
    expect(RackEdits.RACK.explain().generated(), "the rack updater is not on the generated path");
  }

  private static Slot slot(final Long id, final String sku, final int count) {
    final var slot = new Slot();
    slot.setId(id);
    slot.setSku(sku);
    slot.setCount(count);
    return slot;
  }

  // explain and trace print the same tables on both paths: the generated mapper, and one built
  // here, on the runtime path over classes the processor's metadata registers.
  private static void explainTrace() {
    final var shelf = new Shelf();
    shelf.setSku("mug-01");
    shelf.setCount(12);
    shelf.setBin("A4");
    final var wrong = new ArrayList<String>();
    differs(
      wrong,
      WarehouseMappers.TAG.explain().toString(),
      """
      WarehouseMappers.TAG makes a ShelfTag from a Shelf

        FIELD    COMES FROM
        sku      Shelf.sku
        count    Shelf.count
        label    Shelf.bin

        RUNS AS  generated code"""
    );
    differs(
      wrong,
      WarehouseMappers.TAG.trace(shelf).toString(),
      """
      WarehouseMappers.TAG made a ShelfTag

        FIELD  VALUE     COMES FROM
      ✓ sku    "mug-01"  Shelf.sku
      ✓ count  12        Shelf.count
      ✓ label  "A4"      Shelf.bin"""
    );
    final var counted = map(ShelfCount.class).to(ShelfTag.class).set(ShelfTag::label).from(ShelfCount::bin);
    if (!counted.explain().unread().isEmpty()) wrong.add("unread: " + counted.explain().unread());
    differs(
      wrong,
      counted.trace(new ShelfCount("mug-01", "12", "A4")).toString(),
      """
      map(ShelfCount.class).to(ShelfTag.class) made a ShelfTag

        FIELD  VALUE     COMES FROM
      ✓ sku    "mug-01"  ShelfCount.sku
      ✓ count  12        ShelfCount.count
      ✓ label  "A4"      ShelfCount.bin"""
    );
    expect(wrong.isEmpty(), String.join("\n", wrong));
  }

  // Crate is registered nowhere and no chain the processor compiles reaches it, so a chain built
  // here, on the runtime path, cannot read it in an image, and is refused naming the class. On the
  // JVM it maps.
  private static void crateRefused() {
    final var crate = new Crate();
    crate.setSku("mug-01");
    crate.setCount(12);
    crate.setLabel("A4");
    try {
      final var tag = map(Crate.class).to(ShelfTag.class).map(crate);
      expect(!IN_IMAGE, "an unregistered crate was read in the image: " + tag);
      expect(new ShelfTag("mug-01", 12, "A4").equals(tag), "tag: " + tag);
    } catch (final IllegalStateException refused) {
      expect(IN_IMAGE, "a crate was refused on the JVM: " + refused.getMessage());
      expect(
        refused.getMessage().contains("Register " + Crate.class.getName() + " for reflection"),
        "the refusal does not name the class: " + refused.getMessage()
      );
    }
  }

  private static void differs(final List<String> wrong, final String actual, final String expected) {
    if (!actual.strip().equals(expected)) wrong.add("expected:\n" + expected + "\nbut was:\n" + actual);
  }

  private static void shelfRestock() {
    expect(ShelfEdits.STOCK.explain().generated(), "the stock mapper is not on the generated path");
    expect(ShelfEdits.RESTOCK.explain().generated(), "the restock updater is not on the generated path");
    expect(ShelfEdits.STOCK.needs().equals(List.of(Bins.class)), "services: " + ShelfEdits.STOCK.needs());
    expect(ShelfEdits.RESTOCK.needs().equals(List.of(Bins.class)), "services: " + ShelfEdits.RESTOCK.needs());
    final var bins = new Bins("A3");
    final var created = ShelfEdits.STOCK.with(bins).map(new Restock("MUG-01", 24));
    expect("A3-MUG-01".equals(created.getBin()) && created.getCount() == 24, "map: " + created.getBin());
    final var held = new Shelf();
    held.setSku("BAG-04");
    ShelfEdits.RESTOCK.with(bins).replace(held, new Restock("BAG-04", 12));
    expect("A3-BAG-04".equals(held.getBin()) && held.getCount() == 12, "replace: " + held.getBin());
    ShelfEdits.RESTOCK.with(bins).update(held, new Restock("BAG-04", 3));
    expect(held.getCount() == 3, "update: " + held.getCount());
  }

  private static String runtime() {
    return System.getProperty("org.graalvm.nativeimage.imagecode") != null ? "native image" : "JVM";
  }

  private static void expect(final boolean condition, final String message) {
    if (!condition) throw new AssertionError(message);
  }

  private static Result step(final String step, final Runnable body) {
    try {
      body.run();
      return new Result(step, true, null);
    } catch (final Throwable failure) {
      System.err.println("[FAIL] " + step);
      failure.printStackTrace();
      return new Result(step, false, failure.getClass().getSimpleName() + ": " + failure.getMessage());
    }
  }

  /** One step of the run and how it went. */
  public record Result(String step, boolean passed, String detail) {}
}
