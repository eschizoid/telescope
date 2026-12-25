package io.github.eschizoid.telescope.shop;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What the shop's mappers say of themselves, each on the generated code the processor wrote. */
class ExplainedTest {

  private static final String SHOP = "io.github.eschizoid.telescope.shop.";

  @Test
  @DisplayName("the receipt says each word, what maps by name below it, and what the customer never sees")
  void receipt() {
    assertThat(OrderMappers.RECEIPT.explain().toString()).isEqualTo(
      """
      OrderMappers.RECEIPT  Order → Receipt  generated code, %sOrderMappers_RECEIPT
        number        by name
        customerName  set(Receipt::customerName).from(Order::getCustomer, Customer::getName).orElse("walk-in")
        shipTo        by name, Address → AddressView
                        street  by name
                        city    by name
        items         by name, List<Item> → List<ItemView>
                        sku       by name
                        quantity  by name
                        price     by name
        payment       by name, Payment → PaymentView
                        Card → CardView
                          last4  by name
                        PayPal → PayPalView
                          email  by name
        total         set(Receipt::total).from(Order::total)
        not read      Order.customer.email, Order.margin""".formatted(SHOP)
    );
    assertThat(OrderMappers.RECEIPT.explain().unread()).containsExactly("customer.email", "margin");
    assertThat(OrderMappers.RECEIPT.explain().generated()).isTrue();
  }

  @Test
  @DisplayName("a change says what it matches by, what it protects and what it never writes")
  void orderChanges() {
    assertThat(OrderMappers.ORDER_CHANGES.explain().toString()).isEqualTo(
      """
      OrderMappers.ORDER_CHANGES  OrderChanges → Order  generated code, %1$sOrderMappers_ORDER_CHANGES
        items          each(Order::getItems, OrderMappers.ITEM_CHANGE)
                         OrderMappers.ITEM_CHANGE  ItemChange → Item  generated code, %1$sOrderMappers_ITEM_CHANGE
                           sku       matching(Item::getSku)
                           quantity  by name
                           price     protect(Item::getPrice)
        margin         protect(Order::getMargin)
        never written  number, customer, shipTo, payment""".formatted(SHOP)
    );
  }

  @Test
  @DisplayName("a mapper calling a bean names it as written, and the status mapper each constant it makes")
  void beansAndConstants() {
    assertThat(OrderMappers.ITEM.explain().toString()).isEqualTo(
      """
      OrderMappers.ITEM  CartItem → Item  generated code, %sOrderMappers_ITEM
        sku       by name
        quantity  by name
        price     set(Item::getPrice).using(Catalog::price), no Catalog bound""".formatted(SHOP)
    );
    assertThat(OrderMappers.ITEM.with(new Catalog()).explain().toString()).isEqualTo(
      OrderMappers.ITEM.explain().toString().replace("no Catalog bound", "Catalog bound")
    );
    assertThat(OrderMappers.STATUS.explain().toString()).isEqualTo(
      """
      OrderMappers.STATUS  Status → StatusView  generated code, %sOrderMappers_STATUS
        NEW     by name
        PAID    by name
        CLOSED  set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED)""".formatted(SHOP)
    );
    assertThat(OrderMappers.STATUS.explain().unread()).isEmpty();
  }
}
