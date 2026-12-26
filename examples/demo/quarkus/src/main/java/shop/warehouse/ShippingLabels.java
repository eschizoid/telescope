package shop.warehouse;

import static io.github.eschizoid.telescope.Telescope.mapStrict;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.demo.order.Customer;
import io.github.eschizoid.telescope.demo.order.Order;

// spotless:off
/**
 * The warehouse's mapping from an order to its label. It lives in the warehouse's own package, as
 * an application's classes do, outside the telescope packages a native image initializes at build
 * time, so the image finds the code telescope-codegen generates here through its service provider
 * at run time.
 */
public final class ShippingLabels {

  public static final Mapper<Order, ShippingLabel> LABEL = mapStrict(Order.class).to(ShippingLabel.class)
    .set(ShippingLabel::recipient).from(Order::getCustomer, Customer::getName)
    .ignoring(Order::getInternalNotes, Order::getId, Order::getVersion, Customer::getId, Customer::getEmail)
    .ignoring(Order::getStatus, Order::getDelivery, Order::isGiftWrap, Order::getPlacedOn, Order::getDiscountCode)
    .ignoring(Order::getTags, Order::getLines, Order::getPayment);

  private ShippingLabels() {}
}
// spotless:on
