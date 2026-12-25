package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.conversion.EditMapper;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/**
 * The entity guide's Quarkus service layer: the hop between the request types and the entity, in
 * the transaction of the resource that calls it.
 */
@ApplicationScoped
@RequiredArgsConstructor
public class OrderService {

  private final OrderRepository orders;
  private final EditMapper<PlaceOrder, Order> place;
  private final EditMapper<OrderChanges, Order> edits;

  public Optional<Order> get(final String number) {
    return orders.findByNumber(number);
  }

  public List<Order> list(final int page) {
    return orders.findAll().page(page, 20).list();
  }

  public Order create(final PlaceOrder order) {
    final var placed = place.forward(order);
    orders.persist(placed);
    return placed;
  }

  public Optional<Order> change(final String number, final OrderChanges changes) {
    final var changed = orders.findByNumber(number).map(order -> edits.patchInto(order, changes));
    orders.flush();
    return changed;
  }
}
