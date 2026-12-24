package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A row writing a flat source property into the target through a path that steps through
 * properties: forward builds a null object on the way when the value is not null, and backward and
 * patch read a null object on the way as the leaf's null value.
 */
class NestedTargetPathTest {

  public record Address(String city, int zip) {}

  public record Customer(Address address, String name) {}

  public record Order(Customer customer, int qty) {}

  public record OrderDto(String city, int zip, int qty) {}

  public record Phone(String number) {}

  public record Contact(Phone phone, String name) {}

  public record Holder(Contact contact, int qty) {}

  public record Flat(String name, int qty) {}

  private static final Telescope<Order, String> CITY = Telescope.of(Order.class)
    .field(Order::customer)
    .field(Customer::address)
    .field(Address::city);
  private static final Telescope<Order, Integer> ZIP = Telescope.of(Order.class)
    .field(Order::customer)
    .field(Customer::address)
    .field(Address::zip);

  private static Telescope<Holder, String> name() {
    return Telescope.of(Holder.class).field(Holder::contact).field(Contact::name);
  }

  @Test
  @DisplayName("forward builds each null object on a path of three steps, with its other members at their null value")
  void forwardBuildsTheObjectsOnThePath() {
    final var mapper = Telescope.mapperForward(
      OrderDto.class,
      Order.class,
      to(OrderDto::city, CITY),
      to(OrderDto::zip, ZIP)
    );
    assertEquals(new Order(new Customer(new Address("Paris", 75), null), 3), mapper.map(new OrderDto("Paris", 75, 3)));
  }

  @Test
  @DisplayName("forward leaves the object on the path null when the value written through it is null")
  void forwardLeavesANullObjectForANullValue() {
    final var mapper = Telescope.mapperForward(Flat.class, Holder.class, to(Flat::name, name()));
    assertEquals(new Holder(null, 2), mapper.map(new Flat(null, 2)));
    assertEquals(new Holder(new Contact(null, "n"), 2), mapper.map(new Flat("n", 2)));
  }

  public static class Box {

    private Contact contact;
    private int qty;

    public Contact getContact() {
      return contact;
    }

    public void setContact(final Contact contact) {
      this.contact = contact;
    }

    public int getQty() {
      return qty;
    }

    public void setQty(final int qty) {
      this.qty = qty;
    }
  }

  public interface Shape {
    String getLabel();
  }

  public record Framed(Shape shape, int qty) {}

  @Test
  @DisplayName("any mapper refuses a target path through a class no write strategy builds")
  void targetPathThroughAnUnbuildableClassIsRefused() {
    final var path = Telescope.of(Framed.class).field(Framed::shape).field(Shape::getLabel);
    final var refused = assertThrows(IllegalArgumentException.class, () ->
      Telescope.mapperForward(Flat.class, Framed.class, to(Flat::name, path))
    );
    assertEquals(
      PairingMessages.pathIntermediateUnbuildable("Flat", "Framed", "shape.label", "Shape"),
      refused.getMessage()
    );
  }

  public record Labelled(String label, int qty) {}

  @Test
  @DisplayName(
    "a row with a path on both sides refuses, when it is built, a target path through a class no write strategy builds"
  )
  void bothSidedPathThroughAnUnbuildableClassIsRefused() {
    final var path = Telescope.of(Framed.class).field(Framed::shape).field(Shape::getLabel);
    final var refused = assertThrows(IllegalArgumentException.class, () ->
      Telescope.mapperForward(
        Labelled.class,
        Framed.class,
        to(Telescope.of(Labelled.class).field(Labelled::label), path)
      )
    );
    assertEquals(
      PairingMessages.pathIntermediateUnbuildable("Labelled", "Framed", "shape.label", "Shape"),
      refused.getMessage()
    );
  }
}
