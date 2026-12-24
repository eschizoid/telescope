package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A row reading a source path that steps through properties into a flat target property: a null
 * object on the way reads as the leaf's null value forward, and backward and patch build such an
 * object when the value written through it is not null.
 */
class NestedSourcePathTest {

  public record Address(String city, int zip) {}

  public record Customer(Address address, String name) {}

  public record Order(Customer customer, int qty) {}

  public record OrderDto(String city, int zip, int qty) {}

  public record Holder(Customer customer, int qty) {}

  public record HolderDto(String name, int qty) {}

  public record FanDto(String name, String alias, int qty) {}

  private static final Telescope<Order, String> CITY = Telescope.of(Order.class)
    .field(Order::customer)
    .field(Customer::address)
    .field(Address::city);
  private static final Telescope<Order, Integer> ZIP = Telescope.of(Order.class)
    .field(Order::customer)
    .field(Customer::address)
    .field(Address::zip);

  private static Telescope<Holder, String> name() {
    return Telescope.of(Holder.class).field(Holder::customer).field(Customer::name);
  }

  @Test
  @DisplayName("forward reads a null object on a path of three hops as the leaf's null value, a primitive's default")
  void forwardReadsANullObjectAsTheNullValue() {
    final var mapper = Telescope.mapperForward(
      Order.class,
      OrderDto.class,
      to(CITY, OrderDto::city),
      to(ZIP, OrderDto::zip)
    );
    assertEquals(new OrderDto("Paris", 75, 3), mapper.map(new Order(new Customer(new Address("Paris", 75), "n"), 3)));
    assertEquals(new OrderDto(null, 0, 3), mapper.map(new Order(null, 3)));
    assertEquals(new OrderDto(null, 0, 3), mapper.map(new Order(new Customer(null, "n"), 3)));
  }

  public static class Line {

    private String sku;
    private int count;

    public String getSku() {
      return sku;
    }

    public void setSku(final String sku) {
      this.sku = sku;
    }

    public int getCount() {
      return count;
    }

    public void setCount(final int count) {
      this.count = count;
    }
  }

  public static class Cart {

    private Line line;
    private int total;

    public Line getLine() {
      return line;
    }

    public void setLine(final Line line) {
      this.line = line;
    }

    public int getTotal() {
      return total;
    }

    public void setTotal(final int total) {
      this.total = total;
    }
  }

  public static class CartDto {

    private int count = 99;
    private int total;

    public int getCount() {
      return count;
    }

    public void setCount(final int count) {
      this.count = count;
    }

    public int getTotal() {
      return total;
    }

    public void setTotal(final int total) {
      this.total = total;
    }
  }

  @Test
  @DisplayName("a null object on a bean path leaves a primitive setter of the target unwritten")
  void beanPathLeavesAPrimitiveSetterUnwritten() {
    final var mapper = Telescope.mapperForward(
      Cart.class,
      CartDto.class,
      to(Telescope.ofBean(Cart.class).field(Cart::getLine).field(Line::getCount), CartDto::getCount)
    );
    final var cart = new Cart();
    cart.setTotal(2);
    final var dto = mapper.map(cart);
    assertEquals(List.of(99, 2), List.of(dto.getCount(), dto.getTotal()));
  }

  public record Box<T>(T value, String tag) {}

  public record GOrder(Box<Customer> box, int qty) {}

  public record GOrderDto(String name, int qty) {}

  @Test
  @DisplayName("a path through a property a generic record declares with its type variable reads its type argument")
  void pathThroughAGenericPropertyReadsItsTypeArgument() {
    final var mapper = Telescope.mapperForward(
      GOrder.class,
      GOrderDto.class,
      to(Telescope.of(GOrder.class).field(GOrder::box).field(Box::value).field(Customer::name), GOrderDto::name)
    );
    assertEquals(new GOrderDto("n", 3), mapper.map(new GOrder(new Box<>(new Customer(null, "n"), "t"), 3)));
  }

  public interface Shape {
    String label();
  }

  public record Framed(Shape shape, int qty) {}

  public record FramedDto(String label, int qty) {}
}
