package io.github.eschizoid.telescope.demo.spring;

import static io.github.eschizoid.telescope.Telescope.map;
import static io.github.eschizoid.telescope.Telescope.mapStrict;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.demo.order.Customer;

// spotless:off
/**
 * A customer's card and the customer entity: {@code CUSTOMER} builds the entity a sign-up creates,
 * and {@code CARD} reads an entity back into a card. Every property has the same name on both
 * sides, so neither mapper needs a word; {@code CARD} answers a client, so it is a {@code mapStrict},
 * and a property the entity gains stops the build until someone says whether the card shows it. Reading the entity through its getters reads a lazy
 * Hibernate proxy as the {@link Customer} it stands for and fetches its row once.
 */
final class CustomerCards {

  static final Mapper<CustomerCard, Customer> CUSTOMER = map(CustomerCard.class).to(Customer.class);

  static final Mapper<Customer, CustomerCard> CARD = mapStrict(Customer.class).to(CustomerCard.class);

  private CustomerCards() {}
}
// spotless:on
