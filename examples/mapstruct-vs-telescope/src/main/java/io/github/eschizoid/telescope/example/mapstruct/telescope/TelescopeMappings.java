package io.github.eschizoid.telescope.example.mapstruct.telescope;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.example.mapstruct.domain.Customer;
import io.github.eschizoid.telescope.example.mapstruct.domain.LineItem;
import io.github.eschizoid.telescope.example.mapstruct.domain.Order;
import io.github.eschizoid.telescope.example.mapstruct.dto.CustomerDto;
import io.github.eschizoid.telescope.example.mapstruct.dto.OrderDto;
import java.math.BigDecimal;

/**
 * The telescope side of the head-to-head. Each mapper is a {@code map(...).to(...)} chain whose
 * words name only what differs between the two types, and {@code telescope-codegen} compiles each
 * field into a plain Java class at build time, as MapStruct's processor writes {@code
 * OrderMapStructMapperImpl}.
 */
public final class TelescopeMappings {

  private TelescopeMappings() {}

  /**
   * The {@code Customer -> CustomerDto} pair, with its one rename spelled with method references:
   * the bean getter {@code CustomerDto::getContactEmail} and {@code Customer::email}, which the
   * compiler checks and an IDE rename updates. The name maps by name.
   */
  public static final Mapper<Customer, CustomerDto> CUSTOMER_MAPPER = map(Customer.class)
    .to(CustomerDto.class)
    .set(CustomerDto::getContactEmail)
    .from(Customer::email);

  /**
   * The whole {@code Order -> OrderDto} mapping. The source side is immutable records and the
   * target side mutable JavaBeans, which the generated class builds through their no-argument
   * constructors and setters. Every field has the same name on both sides; the customer goes
   * through {@link #CUSTOMER_MAPPER}, which this chain names, since a chain uses only the mappers
   * it names.
   */
  public static final Mapper<Order, OrderDto> ORDER_MAPPER = map(Order.class)
    .to(OrderDto.class)
    .set(OrderDto::getCustomer)
    .from(Order::customer, CUSTOMER_MAPPER);

  /** A deep immutable update, kept as a reusable path value: a path to every line item's price. */
  public static final Telescope<Order, BigDecimal> LINE_PRICES = Telescope.of(Order.class)
    .each(Order::lines)
    .field(LineItem::price);

  /**
   * Multiply every line item's price by {@code rate} and rebuild the whole immutable {@code Order}
   * graph in one typed pass, the original untouched. MapStruct maps {@code A -> B}; it does not
   * read, write, or update a value's interior.
   */
  public static Order applyRate(final Order order, final BigDecimal rate) {
    return LINE_PRICES.update(order, price -> price.multiply(rate));
  }
}
