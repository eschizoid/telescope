package io.github.eschizoid.telescope.demo.spring;

import io.github.eschizoid.telescope.demo.order.Customer;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customers: a sign-up, and the support team's view of who placed an order. Both handlers take and
 * return a {@link CustomerCard}, and map it to and from the {@link Customer} entity through {@link
 * CustomerCards}.
 */
@RestController
class CustomerController {

  private final CustomerRepository customers;
  private final OrderService orders;

  CustomerController(final CustomerRepository customers, final OrderService orders) {
    this.customers = customers;
    this.orders = orders;
  }

  @PostMapping("/customers")
  @Transactional
  ResponseEntity<CustomerCard> signUp(@RequestBody final CustomerCard card) {
    if (customers.findByEmail(card.email()).isPresent()) {
      throw new IllegalStateException("a customer with email " + card.email() + " already exists");
    }
    final var customer = CustomerCards.CUSTOMER.forward(card);
    // A sign-up creates a customer. An id in the body would make the save update that customer.
    customer.setId(null);
    final var saved = customers.save(customer);
    return ResponseEntity.created(URI.create("/customers/" + saved.getId())).body(CustomerCards.CARD.forward(saved));
  }

  /**
   * The customer behind an order. The order holds a lazy Hibernate proxy, which the card mapper
   * reads as the {@code Customer} it stands for, loading its row once.
   */
  @GetMapping("/orders/{number}/customer")
  @Transactional(readOnly = true)
  CustomerCard customerOf(@PathVariable final String number) {
    return CustomerCards.CARD.forward(orders.get(number).getCustomer());
  }
}
