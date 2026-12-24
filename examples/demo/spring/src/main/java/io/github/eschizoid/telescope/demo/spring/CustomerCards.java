package io.github.eschizoid.telescope.demo.spring;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.demo.order.Customer;

/**
 * A customer's card and the customer entity: {@code CUSTOMER} builds the entity a sign-up creates,
 * and {@code CARD} reads an entity back into a card.
 *
 * <p>The fields carry no {@code @Bridge}, so each mapper is built from its rows when the class
 * loads and runs on the runtime path; the processor still verifies the call when it compiles. That
 * is where every mapper can start, and a sign-up or a support lookup does not need generated code.
 * The runtime path reads the entity through its getters, so it reads a lazy Hibernate proxy as the
 * {@link Customer} it stands for and fetches its row once.
 */
final class CustomerCards {

  static final ForwardMapper<CustomerCard, Customer> CUSTOMER = Telescope.mapperForward(
    CustomerCard.class,
    Customer.class
  );

  static final ForwardMapper<Customer, CustomerCard> CARD = Telescope.mapperForward(Customer.class, CustomerCard.class);

  private CustomerCards() {}
}
