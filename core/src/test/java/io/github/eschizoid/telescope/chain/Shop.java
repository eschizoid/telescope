package io.github.eschizoid.telescope.chain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * A small shop the runtime path of a chain is tested on: records, beans, a list, an enum and a
 * sealed payment.
 */
final class Shop {

  private Shop() {}

  record Customer(String name, String email) {}

  record CartItem(String sku, int quantity) {}

  enum Delivery {
    STANDARD,
    EXPRESS,
  }

  sealed interface Payment permits Card, PayPal {}

  record Card(String last4, String token) implements Payment {}

  record PayPal(String email) implements Payment {}

  sealed interface PaymentShown permits CardShown, PayPalShown {}

  record CardShown(String last4) implements PaymentShown {}

  record PayPalShown(String email) implements PaymentShown {}

  record Checkout(String number, Customer customer, List<CartItem> items, Payment payment, Delivery delivery) {}

  public static final class Item {

    private String sku;
    private int quantity;
    private BigDecimal price;

    public String getSku() {
      return sku;
    }

    public void setSku(final String sku) {
      this.sku = sku;
    }

    public int getQuantity() {
      return quantity;
    }

    public void setQuantity(final int quantity) {
      this.quantity = quantity;
    }

    public BigDecimal getPrice() {
      return price;
    }

    public void setPrice(final BigDecimal price) {
      this.price = price;
    }
  }

  public static final class Order {

    private String number;
    private Customer customer;
    private List<Item> items;
    private Payment payment;
    private Delivery delivery;
    private BigDecimal margin;
    private Instant placedAt;

    public String getNumber() {
      return number;
    }

    public void setNumber(final String number) {
      this.number = number;
    }

    public Customer getCustomer() {
      return customer;
    }

    public void setCustomer(final Customer customer) {
      this.customer = customer;
    }

    public List<Item> getItems() {
      return items;
    }

    public void setItems(final List<Item> items) {
      this.items = items;
    }

    public Payment getPayment() {
      return payment;
    }

    public void setPayment(final Payment payment) {
      this.payment = payment;
    }

    public Delivery getDelivery() {
      return delivery;
    }

    public void setDelivery(final Delivery delivery) {
      this.delivery = delivery;
    }

    public BigDecimal getMargin() {
      return margin;
    }

    public void setMargin(final BigDecimal margin) {
      this.margin = margin;
    }

    public Instant getPlacedAt() {
      return placedAt;
    }

    public void setPlacedAt(final Instant placedAt) {
      this.placedAt = placedAt;
    }

    /** What the order comes to, which is no property. */
    public BigDecimal total() {
      return items
        .stream()
        .map(i -> i.getPrice().multiply(BigDecimal.valueOf(i.getQuantity())))
        .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
  }

  record Receipt(String number, String customerName, BigDecimal total, PaymentShown payment) {}

  record PickLine(String sku, int quantity) {}

  record PickList(String number, String delivery, List<PickLine> items) {}

  record WrongReceipt(String number, String customer) {}

  /** Where a parcel stands, as the warehouse keeps it; a lost parcel's constant has a body. */
  enum Stage {
    PACKED,
    SHIPPED,
    LOST {
      @Override
      boolean settled() {
        return true;
      }
    };

    boolean settled() {
      return false;
    }
  }

  /** Where a parcel stands, as its customer sees it. */
  enum StageShown {
    PACKED,
    SHIPPED,
    CLOSED,
  }

  record Parcel(String id, Stage stage, List<Stage> history) {}

  record ParcelShown(String id, StageShown stage, List<StageShown> history) {}

  /** Prices a line of a cart. */
  public static final class Catalog {

    public BigDecimal price(final CartItem item) {
      return BigDecimal.valueOf(item.sku().length());
    }
  }

  /** Works out what an order earns. */
  public static final class Pricing {

    public BigDecimal margin(final Checkout checkout) {
      return BigDecimal.valueOf(checkout.items().size());
    }
  }
}
