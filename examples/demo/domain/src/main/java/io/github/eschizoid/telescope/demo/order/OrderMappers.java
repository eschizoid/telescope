package io.github.eschizoid.telescope.demo.order;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.map;
import static io.github.eschizoid.telescope.Telescope.mapStrict;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.demo.api.BankTransferDto;
import io.github.eschizoid.telescope.demo.api.CardDto;
import io.github.eschizoid.telescope.demo.api.InvoiceDto;
import io.github.eschizoid.telescope.demo.api.LineChanges;
import io.github.eschizoid.telescope.demo.api.NewLine;
import io.github.eschizoid.telescope.demo.api.OrderChanges;
import io.github.eschizoid.telescope.demo.api.OrderDto;
import io.github.eschizoid.telescope.demo.api.OrderLineDto;
import io.github.eschizoid.telescope.demo.api.OrderLineV2Dto;
import io.github.eschizoid.telescope.demo.api.OrderRow;
import io.github.eschizoid.telescope.demo.api.OrderSummary;
import io.github.eschizoid.telescope.demo.api.OrderV2Dto;
import io.github.eschizoid.telescope.demo.api.PaymentDto;
import io.github.eschizoid.telescope.demo.api.PlaceOrder;
import io.github.eschizoid.telescope.demo.api.ShippingDto;
import java.time.format.DateTimeFormatter;

// spotless:off
/**
 * Every mapper the order service uses whose source is one of its own types, each a {@code static
 * final} field whose words name only what differs between the two types. Fields of the same name
 * map without a word, nested objects and lists included.
 *
 * <p>A mapper whose result a client reads is a {@code mapStrict}: every property of the entity is read
 * by a word or named in {@code ignoring}, so a property the entity gains stops the build until
 * someone says whether the client may see it.
 *
 * <p>With {@code telescope-codegen} on the processor path, each field gets a plain Java class named
 * after it, as {@code OrderMappers_DTO}, and the field runs it. Without the processor the same field
 * works its conversions out as it runs.
 */
public final class OrderMappers {

  private OrderMappers() {}

  /** How version 2 writes a date. */
  static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  /** A line as the public API shows it, without what the shop paid for the item. */
  public static final Mapper<OrderLine, OrderLineDto> LINE = mapStrict(OrderLine.class).to(OrderLineDto.class)
    .ignoring(OrderLine::getCostPrice, OrderLine::getOrder);

  /** A card payment without the provider's token. */
  public static final Mapper<Card, CardDto> CARD = mapStrict(Card.class).to(CardDto.class)
    .ignoring(Card::token);

  /** A bank transfer shown by the last four characters of the account. */
  public static final Mapper<BankTransfer, BankTransferDto> BANK = mapStrict(BankTransfer.class).to(BankTransferDto.class)
    .set(BankTransferDto::accountEnding).from(BankTransfer::iban, Masks::lastFour);

  /**
   * The order as the public API shows it: the customer's name read through the customer, the total
   * computed from the lines so it cannot drift from them, and the tracking number only once the
   * order has shipped. The internal notes and the identifiers stay behind. Lines map through
   * {@link #LINE}, and the payment through {@link #CARD} or {@link #BANK} by its case.
   */
  public static final Mapper<Order, OrderDto> DTO = mapStrict(Order.class).to(OrderDto.class)
    .set(OrderDto::customerName).from(Order::getCustomer, Customer::getName)
    .set(OrderDto::total).from(Pricing::total)
    .set(OrderDto::shipping).from(order -> OrderRules.shipped(order) ? new ShippingDto(order.getTrackingNumber()) : null)
    .set(OrderDto::payment).from(Order::getPayment, OrderMappers::payment)
    .each(OrderDto::lines, LINE)
    .ignoring(Order::getInternalNotes, Order::getId, Customer::getId, Customer::getEmail);

  /** One row of the order list. */
  public static final Mapper<Order, OrderSummary> SUMMARY = mapStrict(Order.class).to(OrderSummary.class)
    .set(OrderSummary::customerName).from(Order::getCustomer, Customer::getName)
    .set(OrderSummary::total).from(Pricing::total)
    .ignoring(Order::getInternalNotes, Order::getId, Order::getVersion, Customer::getId, Customer::getEmail)
    .ignoring(Order::getDelivery, Order::isGiftWrap, Order::getPlacedOn, Order::getDiscountCode, Order::getTags)
    .ignoring(Order::getLines, Order::getPayment, Order::getTrackingNumber);

  /**
   * One row of the back office's dashboard. The tags have the same type on both sides, so the row
   * takes a copy of the order's list. With {@code telescope-jpa} on the class path, a list
   * Hibernate has not loaded is handed across as it is instead, so mapping a page of rows does not
   * load each order's tags.
   */
  public static final Mapper<Order, OrderRow> ROW = mapStrict(Order.class).to(OrderRow.class)
    .set(OrderRow::customerName).from(Order::getCustomer, Customer::getName)
    .ignoring(Order::getInternalNotes, Order::getId, Order::getVersion, Customer::getId, Customer::getEmail)
    .ignoring(Order::getDiscountCode, Order::getLines, Order::getPayment, Order::getTrackingNumber);

  /**
   * A line as version 2 shows it. The quantity widens from {@code int} to {@code long} by name, and
   * the price is written with two decimals.
   */
  public static final Mapper<OrderLine, OrderLineV2Dto> V2_LINE = mapStrict(OrderLine.class).to(OrderLineV2Dto.class)
    .set(OrderLineV2Dto::product).from(OrderLine::getSku)
    .set(OrderLineV2Dto::price).from(OrderLine::getUnitPrice, Pricing::twoPlaces)
    .ignoring(OrderLine::getCostPrice, OrderLine::getOrder, OrderLine::getId);

  /**
   * The order as version 2 shows it. The status converts from the enum to its name and the tags
   * from a list to a set by name; the date and the total are written as text.
   */
  public static final Mapper<Order, OrderV2Dto> V2 = mapStrict(Order.class).to(OrderV2Dto.class)
    .set(OrderV2Dto::buyer).from(Order::getCustomer, Customer::getName)
    .set(OrderV2Dto::coupon).from(Order::getDiscountCode).orElse("NONE")
    .set(OrderV2Dto::placedOn).from(Order::getPlacedOn, DAY::format)
    .set(OrderV2Dto::total).from(Pricing::totalText)
    .each(OrderV2Dto::lines, V2_LINE)
    .ignoring(Order::getInternalNotes, Order::getId, Order::getVersion, Customer::getId, Customer::getEmail)
    .ignoring(Order::getDelivery, Order::isGiftWrap, Order::getPayment, Order::getTrackingNumber);

  /**
   * A line as a client sends it in a new order: a SKU and a quantity. The name, the price and the
   * cost come from the {@link Catalog} bean. The line's identifier is generated and its order is
   * the back-reference {@code mappedBy} names, so neither needs a word.
   */
  public static final Mapper<NewLine, OrderLine> NEW_LINE = map(NewLine.class).to(OrderLine.class)
    .set(OrderLine::getName).fromService(Catalog::name)
    .set(OrderLine::getUnitPrice).fromService(Catalog::price)
    .set(OrderLine::getCostPrice).fromService(Catalog::cost);

  /**
   * A new order, built from the request that places it, its lines through {@link #NEW_LINE} and
   * added through {@link Order#addLine(OrderLine)}, which points each line back at its order. The
   * service looks the customer up by email itself and fills what only it knows, which the mapper
   * leaves empty on purpose.
   */
  public static final Mapper<PlaceOrder, Order> PLACE = map(PlaceOrder.class).to(Order.class)
    .set(Order::getNumber).to(null)
    .set(Order::getCustomer).to(null)
    .set(Order::getStatus).to(null)
    .set(Order::getPlacedOn).to(null)
    .set(Order::getTrackingNumber).to(null)
    .set(Order::getInternalNotes).to(null)
    .each(Order::getLines, NEW_LINE);

  /**
   * A line of a PATCH: one sent with its {@code id} changes the order's line of that id, and one
   * sent without is a new line, priced once from the {@link Catalog} bean.
   */
  public static final Updater<LineChanges, OrderLine> LINE_CHANGES = apply(LineChanges.class).to(OrderLine.class)
    .matching(OrderLine::getId)
    .setOnce(OrderLine::getSku).from(LineChanges::sku)
    .setOnce(OrderLine::getName).fromService(Catalog::name)
    .setOnce(OrderLine::getUnitPrice).fromService(Catalog::price)
    .setOnce(OrderLine::getCostPrice).fromService(Catalog::cost);

  /**
   * The body of a PATCH, written into the order the persistence context manages: only what the
   * client sent, its lines through {@link #LINE_CHANGES}. The version travels with the change, and
   * the service compares it. A field the request does not name is left as the order holds it.
   */
  public static final Updater<OrderChanges, Order> CHANGES = apply(OrderChanges.class).to(Order.class)
    .each(Order::getLines, LINE_CHANGES)
    .ignoring(OrderChanges::version)
    .protect(Order::getStatus, Order::getInternalNotes);

  /**
   * An invoice, from what the desk gathers for it: the order, the seller and the order's totals.
   */
  public static final Mapper<Billing, InvoiceDto> INVOICE = mapStrict(Billing.class).to(InvoiceDto.class)
    .set(InvoiceDto::number).from(Billing::order, Order::getNumber)
    .set(InvoiceDto::issuedOn).from(Billing::order, Order::getPlacedOn)
    .set(InvoiceDto::billTo).from(Billing::order, Order::getCustomer, Customer::getName)
    .set(InvoiceDto::email).from(Billing::order, Order::getCustomer, Customer::getEmail)
    .set(InvoiceDto::sellerName).from(Billing::seller, Seller::sellerName)
    .set(InvoiceDto::sellerVatId).from(Billing::seller, Seller::sellerVatId)
    .set(InvoiceDto::subtotal).from(Billing::totals, Totals::subtotal)
    .set(InvoiceDto::discount).from(Billing::totals, Totals::discount)
    .set(InvoiceDto::total).from(Billing::totals, Totals::total)
    .ignoring(Order::getInternalNotes, Order::getId, Order::getVersion, Customer::getId, Order::getStatus)
    .ignoring(Order::getDelivery, Order::isGiftWrap, Order::getDiscountCode, Order::getTags, Order::getLines)
    .ignoring(Order::getPayment, Order::getTrackingNumber);

  /** A payment as the public API shows it, each case through its own mapper. */
  public static PaymentDto payment(final Payment payment) {
    return switch (payment) {
      case Card card -> CARD.map(card);
      case BankTransfer bank -> BANK.map(bank);
    };
  }
}
// spotless:on
