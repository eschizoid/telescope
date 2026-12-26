package io.github.eschizoid.telescope.shop;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What the shop's mappers say of themselves, each on the generated code the processor wrote. */
class ExplainedTest {

  @Test
  @DisplayName(
    "the receipt says where each field comes from, opens what maps by name, and what the customer never sees"
  )
  void receipt() {
    assertThat(OrderMappers.RECEIPT.explain().toString()).isEqualTo(
      """
      OrderMappers.RECEIPT makes a Receipt from an Order

        FIELD         COMES FROM
        number        Order.number
        customerName  Order.customer.name, or "walk-in" if missing
        shipTo        Order.shipTo, field by field
          street      Address.street
          city        Address.city
        items         Order.items, each one field by field
          sku         Item.sku
          quantity    Item.quantity
          price       Item.price
        payment       Order.payment, case by case
          CardView    a Card, field by field
            last4     Card.last4
          PayPalView  a PayPal, field by field
            email     PayPal.email
        total         Order.total()

        NOT USED      Order.customer.email, Order.margin
        RUNS AS       generated code"""
    );
    assertThat(OrderMappers.RECEIPT.explain().unread()).containsExactly("customer.email", "margin");
    assertThat(OrderMappers.RECEIPT.explain().generated()).isTrue();
  }

  @Test
  @DisplayName("a change says what changes each field, what it protects and what it never changes")
  void orderChanges() {
    assertThat(OrderMappers.ORDER_CHANGES.explain().toString()).isEqualTo(
      """
      OrderMappers.ORDER_CHANGES changes an Order with an OrderChanges

        FIELD        CHANGED BY
        items        OrderChanges.items, each one by ITEM_CHANGE; items not sent stay on update
        margin       nothing, protected

        NOT CHANGED  Order.number, Order.customer, Order.shipTo, Order.payment
        RUNS AS      generated code"""
    );
    assertThat(OrderMappers.ITEM_CHANGE.explain().toString()).isEqualTo(
      """
      OrderMappers.ITEM_CHANGE changes an Item with an ItemChange

        FIELD     CHANGED BY
        sku       finds the element: ItemChange.sku; an ItemChange without one makes a new one
        quantity  ItemChange.quantity, if sent
        price     nothing, protected

        RUNS AS   generated code"""
    );
  }

  @Test
  @DisplayName("a mapper calling a bean names it and whether one is handed over, and the status mapper each constant")
  void beansAndConstants() {
    assertThat(OrderMappers.ITEM.explain().toString()).isEqualTo(
      """
      OrderMappers.ITEM makes an Item from a CartItem

        FIELD     COMES FROM
        sku       CartItem.sku
        quantity  CartItem.quantity
        price     the Catalog service's price, asked for each CartItem; no Catalog handed over yet

        RUNS AS   generated code"""
    );
    assertThat(OrderMappers.ITEM.with(new Catalog()).explain().toString()).isEqualTo(
      OrderMappers.ITEM.explain().toString().replace("; no Catalog handed over yet", "")
    );
    assertThat(OrderMappers.ORDER.with(new Catalog(), new Pricing()).explain().toString()).isEqualTo(
      """
      OrderMappers.ORDER makes an Order from a Checkout

        FIELD     COMES FROM
        number    Checkout.number
        customer  Checkout.customer
        shipTo    Checkout.shipTo
        items     Checkout.items, each one by ITEM
        payment   Checkout.payment
        margin    the Pricing service's margin, asked for each Checkout

        RUNS AS   generated code"""
    );
    assertThat(OrderMappers.STATUS.explain().toString()).isEqualTo(
      """
      OrderMappers.STATUS makes a StatusView from a Status

        CONSTANT  COMES FROM
        NEW       Status.NEW
        PAID      Status.PAID
        CLOSED    Status.ARCHIVED and Status.DELETED

        RUNS AS   generated code"""
    );
    assertThat(OrderMappers.STATUS.explain().unread()).isEmpty();
  }
}
