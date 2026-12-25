package io.github.eschizoid.telescope.consumer;

import io.quarkus.hibernate.orm.panache.PanacheRepository;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Optional;

/** The entity guide's Quarkus repository of orders. */
@ApplicationScoped
public class OrderRepository implements PanacheRepository<Order> {

  public Optional<Order> findByNumber(final String number) {
    return find("number", number).firstResultOptional();
  }
}
