package io.github.eschizoid.telescope.demo.api;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

// spotless:off
/**
 * The mappers from the shapes requests arrive in to {@link PlaceOrder}, the one shape the service
 * places an order from.
 */
public final class RequestMappers {

  private RequestMappers() {}

  /** One item of the mobile app's order, whose two fields the app names its own way. */
  public static final Mapper<NewLineV2, NewLine> V2_LINE = map(NewLineV2.class).to(NewLine.class)
    .set(NewLine::sku).from(NewLineV2::product)
    .set(NewLine::quantity).from(NewLineV2::qty);

  /**
   * The mobile app's order, mapped to the request the service places orders from. The app names
   * three fields its own way, so each item converts through {@link #V2_LINE}, named after the step
   * reading the app's items; the app's set of labels becomes the service's list of tags by name.
   */
  public static final Mapper<PlaceOrderV2, PlaceOrder> V2 = map(PlaceOrderV2.class).to(PlaceOrder.class)
    .set(PlaceOrder::customerEmail).from(PlaceOrderV2::buyerEmail)
    .set(PlaceOrder::discountCode).from(PlaceOrderV2::coupon)
    .set(PlaceOrder::lines).from(PlaceOrderV2::items, V2_LINE);

  /**
   * One line of a partner's order. Partners type SKUs by hand, with stray spaces and in lower case,
   * so each is cleaned the way the service writes one; the quantity converts to an {@code int}.
   */
  public static final Mapper<ImportedLine, NewLine> IMPORT_LINE = map(ImportedLine.class).to(NewLine.class)
    .set(NewLine::sku).from(ImportedLine::sku, Skus::clean);

  /**
   * A partner sends every value as text, and every field has the name the service uses: the
   * delivery converts to the enum by its constant's name and the gift wrap flag to a {@code
   * boolean}, false where the partner leaves it out, and each line converts through {@link
   * #IMPORT_LINE}. A partner's order carries no payment and no tags.
   */
  public static final Mapper<ImportedOrder, PlaceOrder> IMPORT = map(ImportedOrder.class).to(PlaceOrder.class)
    .set(PlaceOrder::giftWrap).from(ImportedOrder::giftWrap).orElse(false)
    .set(PlaceOrder::payment).to(null)
    .set(PlaceOrder::tags).to(null)
    .each(PlaceOrder::lines, IMPORT_LINE);
}
// spotless:on
